package com.bit.workspace

import com.bit.agent.harness.coding.Diff
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.CreateBranchCommand
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ListBranchCommand
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.dircache.DirCacheIterator
import org.eclipse.jgit.ignore.IgnoreNode
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.FileTreeIterator
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

enum class GitBadge(val code: String) {
    MODIFIED("M"),
    ADDED("A"),
    DELETED("D"),
    UNTRACKED("?")
}

data class GitFileStatusItem(
    val relPath: String,
    val badge: GitBadge,
    val staged: Boolean
)

data class GitStatusSnapshot(
    val isRepo: Boolean,
    val branch: String = "",
    val aheadCount: Int = 0,
    val behindCount: Int = 0,
    val staged: List<GitFileStatusItem> = emptyList(),
    val unstaged: List<GitFileStatusItem> = emptyList(),
    val statusByPath: Map<String, GitBadge> = emptyMap(),
    val remotes: List<Pair<String, String>> = emptyList()
)

data class GitCommitSummary(
    val fullHash: String,
    val shortHash: String,
    val message: String,
    val authorName: String,
    val authorEmail: String,
    val timeSec: Int,
    val parentHashes: List<String>
)

data class GitBranchItem(
    val name: String,
    val fullName: String,
    val isCurrent: Boolean,
    val isRemote: Boolean
)

data class GitStashItem(
    val index: Int,
    val refName: String,
    val message: String
)

/**
 * In-process Eclipse JGit client running all Git operations strictly off the main thread on Dispatchers.IO.
 */
object JGitWorkspaceClient {

    suspend fun status(repoDir: File): GitStatusSnapshot = withContext(Dispatchers.IO) {
        val gitDir = File(repoDir, ".git")
        if (!gitDir.exists()) {
            return@withContext GitStatusSnapshot(isRepo = false)
        }
        runCatching {
            Git.open(repoDir).use { git ->
                val repo = git.repository
                val branch = runCatching { repo.branch }.getOrDefault("HEAD")
                val status = git.status().call()

                val stagedList = mutableListOf<GitFileStatusItem>()
                val unstagedList = mutableListOf<GitFileStatusItem>()
                val map = LinkedHashMap<String, GitBadge>()

                status.added.sorted().forEach { p ->
                    stagedList += GitFileStatusItem(p, GitBadge.ADDED, staged = true)
                    map[p] = GitBadge.ADDED
                }
                status.changed.sorted().forEach { p ->
                    stagedList += GitFileStatusItem(p, GitBadge.MODIFIED, staged = true)
                    map[p] = GitBadge.MODIFIED
                }
                status.removed.sorted().forEach { p ->
                    stagedList += GitFileStatusItem(p, GitBadge.DELETED, staged = true)
                    map[p] = GitBadge.DELETED
                }

                status.modified.sorted().forEach { p ->
                    unstagedList += GitFileStatusItem(p, GitBadge.MODIFIED, staged = false)
                    map.putIfAbsent(p, GitBadge.MODIFIED)
                }
                status.missing.sorted().forEach { p ->
                    unstagedList += GitFileStatusItem(p, GitBadge.DELETED, staged = false)
                    map.putIfAbsent(p, GitBadge.DELETED)
                }
                val gitIgnoreRules = loadRootGitIgnore(repoDir)
                status.untracked.sorted().forEach { p ->
                    if (!isIgnoredByFallback(gitIgnoreRules, p)) {
                        unstagedList += GitFileStatusItem(p, GitBadge.UNTRACKED, staged = false)
                        map.putIfAbsent(p, GitBadge.UNTRACKED)
                    }
                }

                val tracking = runCatching {
                    org.eclipse.jgit.lib.BranchTrackingStatus.of(repo, branch)
                }.getOrNull()

                val remotes = git.remoteList().call().mapNotNull { r ->
                    val url = r.urIs.firstOrNull()?.toString() ?: return@mapNotNull null
                    r.name to url
                }

                GitStatusSnapshot(
                    isRepo = true,
                    branch = branch,
                    aheadCount = tracking?.aheadCount ?: 0,
                    behindCount = tracking?.behindCount ?: 0,
                    staged = stagedList,
                    unstaged = unstagedList,
                    statusByPath = map,
                    remotes = remotes
                )
            }
        }.getOrElse {
            GitStatusSnapshot(isRepo = false)
        }
    }

    suspend fun initRepo(repoDir: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            repoDir.mkdirs()
            Git.init().setDirectory(repoDir).setInitialBranch("main").call().use { git ->
                git.repository.config.apply {
                    setString("core", null, "autocrlf", "false")
                    save()
                }
            }
            Unit
        }
    }

    suspend fun stageFile(repoDir: File, relPath: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val disk = File(repoDir, relPath)
                if (disk.exists()) {
                    git.add().addFilepattern(relPath).call()
                } else {
                    git.rm().addFilepattern(relPath).call()
                }
            }
            Unit
        }
    }

    suspend fun stageAll(repoDir: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                git.add().addFilepattern(".").call()
                git.add().setUpdate(true).addFilepattern(".").call()
            }
            Unit
        }
    }

    suspend fun unstageFile(repoDir: File, relPath: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val hasHead = runCatching { git.repository.resolve("HEAD") != null }.getOrDefault(false)
                if (hasHead) {
                    git.reset().addPath(relPath).call()
                } else {
                    git.rm().setCached(true).addFilepattern(relPath).call()
                }
            }
            Unit
        }
    }

    suspend fun discardChanges(repoDir: File, relPath: String, badge: GitBadge): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (badge == GitBadge.UNTRACKED) {
                File(repoDir, relPath).deleteRecursively()
            } else {
                Git.open(repoDir).use { git ->
                    git.checkout().addPath(relPath).call()
                }
            }
            Unit
        }
    }

    suspend fun diffFile(repoDir: File, relPath: String, staged: Boolean): String = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val repo = git.repository
                val out = ByteArrayOutputStream()
                DiffFormatter(out).use { df ->
                    df.setRepository(repo)
                    df.pathFilter = org.eclipse.jgit.treewalk.filter.PathFilter.create(relPath)
                    val entries = if (staged) {
                        val headId = repo.resolve("HEAD^{tree}")
                        val reader = repo.newObjectReader()
                        val oldIter = CanonicalTreeParser().apply {
                            if (headId != null) reset(reader, headId)
                        }
                        val newIter = DirCacheIterator(repo.readDirCache())
                        df.scan(oldIter, newIter)
                    } else {
                        val oldIter = DirCacheIterator(repo.readDirCache())
                        val newIter = FileTreeIterator(repo)
                        df.scan(oldIter, newIter)
                    }
                    entries.forEach { df.format(it) }
                }
                val formatted = out.toString(StandardCharsets.UTF_8.name())
                if (formatted.isNotBlank()) formatted else {
                    val disk = File(repoDir, relPath)
                    if (disk.exists() && disk.isFile) {
                        val txt = runCatching { disk.readText() }.getOrDefault("")
                        if (txt.isNotBlank()) Diff.unified("", txt, relPath) else ""
                    } else ""
                }
            }
        }.getOrDefault("")
    }

    suspend fun commit(
        repoDir: File,
        message: String,
        authorName: String = "BIT User",
        authorEmail: String = "bit@local.device",
        amend: Boolean = false
    ): Result<GitCommitSummary> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val rev: RevCommit = git.commit()
                    .setMessage(message.trim())
                    .setAuthor(authorName.ifBlank { "BIT User" }, authorEmail.ifBlank { "bit@local.device" })
                    .setAmend(amend)
                    .call()
                rev.toSummary()
            }
        }
    }

    suspend fun history(repoDir: File, maxCount: Int = 50): List<GitCommitSummary> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val headId = git.repository.resolve("HEAD") ?: return@use emptyList()
                git.log().add(headId).setMaxCount(maxCount).call().map { it.toSummary() }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun commitDiff(repoDir: File, commitHash: String): String = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val repo = git.repository
                val objId = repo.resolve(commitHash) ?: return@use ""
                RevWalk(repo).use { rw ->
                    val commit = rw.parseCommit(objId)
                    val out = ByteArrayOutputStream()
                    DiffFormatter(out).use { df ->
                        df.setRepository(repo)
                        val reader = repo.newObjectReader()
                        val newTree = CanonicalTreeParser().apply { reset(reader, commit.tree.id) }
                        val oldTree = CanonicalTreeParser().apply {
                            if (commit.parentCount > 0) {
                                val parent = rw.parseCommit(commit.getParent(0).id)
                                reset(reader, parent.tree.id)
                            }
                        }
                        val entries = df.scan(oldTree, newTree)
                        entries.forEach { df.format(it) }
                    }
                    out.toString(StandardCharsets.UTF_8.name())
                }
            }
        }.getOrDefault("")
    }

    suspend fun branches(repoDir: File): List<GitBranchItem> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val current = runCatching { git.repository.fullBranch }.getOrDefault("")
                git.branchList()
                    .setListMode(ListBranchCommand.ListMode.ALL)
                    .call()
                    .map { ref ->
                        val isRemote = ref.name.startsWith("refs/remotes/")
                        val shortName = ref.name
                            .removePrefix("refs/heads/")
                            .removePrefix("refs/remotes/")
                        GitBranchItem(
                            name = shortName,
                            fullName = ref.name,
                            isCurrent = ref.name == current,
                            isRemote = isRemote
                        )
                    }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun createBranch(repoDir: File, name: String, checkout: Boolean = true): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                if (checkout) {
                    git.checkout().setCreateBranch(true).setName(name.trim()).call()
                } else {
                    git.branchCreate().setName(name.trim()).call()
                }
            }
            Unit
        }
    }

    suspend fun checkoutBranch(repoDir: File, branchName: String, isRemote: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                if (isRemote) {
                    val localName = branchName.substringAfter('/')
                    val existing = git.branchList().call().any { it.name == "refs/heads/$localName" }
                    if (existing) {
                        git.checkout().setName(localName).call()
                    } else {
                        git.checkout()
                            .setCreateBranch(true)
                            .setName(localName)
                            .setUpstreamMode(CreateBranchCommand.SetupUpstreamMode.TRACK)
                            .setStartPoint("origin/$localName")
                            .call()
                    }
                } else {
                    git.checkout().setName(branchName).call()
                }
            }
            Unit
        }
    }

    suspend fun deleteBranch(repoDir: File, branchName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                git.branchDelete().setBranchNames(branchName).setForce(true).call()
            }
            Unit
        }
    }

    suspend fun stashList(repoDir: File): List<GitStashItem> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                git.stashList().call().mapIndexed { idx, commit ->
                    GitStashItem(
                        index = idx,
                        refName = "stash@{$idx}",
                        message = commit.shortMessage.ifBlank { "WIP stash $idx" }
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun stashSave(repoDir: File, message: String?): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val cmd = git.stashCreate().setIncludeUntracked(true)
                if (!message.isNullOrBlank()) cmd.setWorkingDirectoryMessage(message.trim())
                cmd.call()
            }
            Unit
        }
    }

    suspend fun stashApply(repoDir: File, index: Int, dropAfter: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                git.stashApply().setStashRef("stash@{$index}").call()
                if (dropAfter) {
                    git.stashDrop().setStashRef(index).call()
                }
            }
            Unit
        }
    }

    suspend fun stashDrop(repoDir: File, index: Int): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                git.stashDrop().setStashRef(index).call()
            }
            Unit
        }
    }

    suspend fun addRemote(repoDir: File, name: String = "origin", url: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val exists = git.remoteList().call().any { it.name == name }
                if (exists) {
                    git.remoteSetUrl().setRemoteName(name).setRemoteUri(URIish(url.trim())).call()
                } else {
                    git.remoteAdd().setName(name).setUri(URIish(url.trim())).call()
                }
            }
            Unit
        }
    }

    suspend fun fetch(repoDir: File, token: String?): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val cmd = git.fetch()
                if (!token.isNullOrBlank()) {
                    cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider("x-access-token", token))
                }
                val res = cmd.call()
                "Fetched ${res.trackingRefUpdates.size} ref updates"
            }
        }
    }

    suspend fun pull(repoDir: File, token: String?): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val cmd = git.pull()
                if (!token.isNullOrBlank()) {
                    cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider("x-access-token", token))
                }
                val res = cmd.call()
                if (res.isSuccessful) "Pulled latest changes" else "Pull finished with conflicts"
            }
        }
    }

    suspend fun push(
        repoDir: File,
        token: String?,
        remote: String = "origin",
        branch: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val cmd = git.push().setRemote(remote)
                if (!branch.isNullOrBlank()) {
                    cmd.setRefSpecs(org.eclipse.jgit.transport.RefSpec("refs/heads/$branch:refs/heads/$branch"))
                }
                if (!token.isNullOrBlank()) {
                    cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider("x-access-token", token))
                }
                val results = cmd.call()
                val updates = results.flatMap { it.remoteUpdates }
                val failures = updates.filter { update ->
                    update.status != org.eclipse.jgit.transport.RemoteRefUpdate.Status.OK &&
                        update.status != org.eclipse.jgit.transport.RemoteRefUpdate.Status.UP_TO_DATE
                }
                if (failures.isNotEmpty()) {
                    val detail = failures.joinToString("; ") { u ->
                        val ref = u.remoteName.substringAfterLast('/')
                        "$ref: ${u.status}${u.message?.let { m -> " ($m)" }.orEmpty()}"
                    }
                    throw IllegalStateException("Push rejected: $detail")
                }
                val msgs = updates.joinToString(", ") {
                    "${it.remoteName.substringAfterLast('/')}: ${it.status}"
                }
                msgs.ifBlank { "Pushed to $remote" }
            }
        }
    }

    suspend fun cloneRepo(url: String, targetDir: File, token: String?): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            targetDir.mkdirs()
            val cmd = Git.cloneRepository()
                .setURI(url.trim())
                .setDirectory(targetDir)
            if (!token.isNullOrBlank()) {
                cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider("x-access-token", token))
            }
            cmd.call().close()
            Unit
        }
    }

    private fun RevCommit.toSummary() = GitCommitSummary(
        fullHash = id.name,
        shortHash = id.name.take(7),
        message = fullMessage.trim(),
        authorName = authorIdent?.name ?: "Unknown",
        authorEmail = authorIdent?.emailAddress ?: "",
        timeSec = commitTime,
        parentHashes = parents.map { it.id.name }
    )

    private fun loadRootGitIgnore(repoDir: File): IgnoreNode? {
        val f = File(repoDir, ".gitignore")
        if (!f.exists() || !f.isFile) return null
        return runCatching {
            IgnoreNode().apply {
                f.inputStream().use { parse(it) }
            }
        }.getOrNull()
    }

    private fun isIgnoredByFallback(node: IgnoreNode?, relPath: String): Boolean {
        if (node == null) return false
        return node.isIgnored(relPath, false) == IgnoreNode.MatchResult.IGNORED
    }
}
