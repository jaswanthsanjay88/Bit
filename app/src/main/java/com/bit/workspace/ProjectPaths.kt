package com.bit.workspace

import java.io.File
import java.nio.file.Path

/**
 * Project file and path resolution utility.
 * Enforces canonical jail containment using java.nio.file.Path.toRealPath().startsWith(projectRoot.toRealPath()).
 *
 * Invariants:
 * 1. Project containment stays strictly at the project folder, not the container workspace root.
 * 2. Prefix collision safe: /ws/proj-evil is rejected when project is /ws/proj (Path.startsWith checks path components).
 * 3. Symlink resolution safe: symlinks pointing outside projectRoot are rejected.
 * 4. Folder names are strictly validated (no slashes, no '..', non-empty).
 */
object ProjectPaths {

    fun validateFolderName(name: String, existingNames: Collection<String> = emptyList()): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return "Folder name cannot be empty"
        if (trimmed.contains("/") || trimmed.contains("\\")) return "Folder name cannot contain slashes"
        if (trimmed == ".." || trimmed.contains("..")) return "Folder name cannot contain '..'"
        if (trimmed == "." || trimmed.startsWith(".")) return "Folder name cannot start with '.'"
        if (existingNames.any { it.equals(trimmed, ignoreCase = true) }) return "A project folder with this name already exists"
        return null
    }

    fun normalizeWorkspaceRelativePath(userPath: String): String {
        // Strip stray backslashes before '/': e.g. \/ -> /
        var clean = userPath.trim().replace(Regex("""\\+/"""), "/")
        clean = clean.replace('\\', '/')
        clean = clean.replace(Regex("""/{2,}"""), "/").trim()

        // Strip leading ./
        if (clean.startsWith("./")) {
            clean = clean.removePrefix("./").trim()
        }

        return when {
            clean.isEmpty() || clean == "." || clean == "/" || clean == "workspace" || clean == "/workspace" || clean == "workspace/" || clean == "/workspace/" -> ""
            clean.startsWith("/workspace/") -> clean.removePrefix("/workspace/").trimStart('/')
            clean.startsWith("workspace/") -> clean.removePrefix("workspace/").trimStart('/')
            else -> clean.trimStart('/')
        }
    }

    /**
     * Resolves a file path against the project root and enforces containment.
     * Throws SecurityException on path traversal, symlink escapes, or unauthorized root escapes.
     */
    fun resolveProjectFile(projectRoot: File, userPath: String): File {
        val rootCanonical = projectRoot.canonicalFile
        val rootPath: Path = if (rootCanonical.exists()) {
            rootCanonical.toPath().toRealPath()
        } else {
            rootCanonical.toPath().toAbsolutePath().normalize()
        }

        val relative = normalizeWorkspaceRelativePath(userPath)
        if (relative.isEmpty()) return rootCanonical

        val clean = userPath.trim().replace(Regex("""\\+/"""), "/").replace('\\', '/').replace(Regex("""/{2,}"""), "/").trim()

        // Reject raw host paths
        if (clean.startsWith("/data/data/") || clean.startsWith("/data/user/")) {
            throw SecurityException("Access denied: host paths are not accepted. Use /workspace relative paths.")
        }

        // Block explicit attempts to traverse to sensitive host roots
        val sensitivePrefixes = listOf("/etc", "/system", "/proc", "/sys", "/dev", "vault", ".ssh")
        if (sensitivePrefixes.any { clean == it || clean.startsWith("$it/") || clean.contains("/$it/") }) {
            throw SecurityException("Access denied: path traverses outside project root ('$userPath')")
        }

        // Virtual /workspace or workspace/ prefix always maps into project root
        val isExplicitAbsolute = File(userPath).isAbsolute && !clean.startsWith("/workspace") && !clean.startsWith("workspace")
        val target = if (isExplicitAbsolute) {
            val candidate = File(userPath).canonicalFile
            if (candidate.path.startsWith(rootCanonical.path)) {
                candidate
            } else {
                File(rootCanonical, relative).canonicalFile
            }
        } else {
            File(rootCanonical, relative).canonicalFile
        }

        // Strict containment verification
        val isContained = if (target.exists()) {
            val realTarget = target.toPath().toRealPath()
            realTarget.startsWith(rootPath)
        } else {
            // Verify normalized target path against rootPath
            val normTarget = target.toPath().toAbsolutePath().normalize()
            if (!normTarget.startsWith(rootPath)) {
                false
            } else {
                // Check closest existing parent for symlink bypass
                var existingParent = target.parentFile
                while (existingParent != null && !existingParent.exists()) {
                    existingParent = existingParent.parentFile
                }
                if (existingParent != null) {
                    val realParent = existingParent.toPath().toRealPath()
                    realParent.startsWith(rootPath)
                } else {
                    true
                }
            }
        }

        if (!isContained) {
            throw SecurityException("Access denied: path traverses outside project root ('$userPath')")
        }

        return target
    }

    /**
     * Checks if candidate file is located inside projectRoot using Path real path resolution.
     */
    fun isInsideProject(projectRoot: File, candidate: File): Boolean {
        return try {
            val rootCanonical = projectRoot.canonicalFile
            val rootPath = if (rootCanonical.exists()) rootCanonical.toPath().toRealPath() else rootCanonical.toPath().toAbsolutePath().normalize()
            val targetPath = if (candidate.exists()) candidate.toPath().toRealPath() else candidate.canonicalFile.toPath().toAbsolutePath().normalize()
            targetPath.startsWith(rootPath)
        } catch (_: Exception) {
            false
        }
    }
}
