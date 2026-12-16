package com.bit.ui.screen.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.data.SetupDataStore
import com.bit.data.TermsDataStore
import com.bit.models.enums.PathType
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import com.bit.ui.bitbot.BitExpression
import com.bit.ui.bitbot.InteractiveBitBot
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private val BrandGreen = Color(0xFF22C55E) // Mint Green pill button from storyboard
private val DarkBg = Color(0xFF09090B)
private val CardBg = Color(0xFF141418)

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalSteps = 6
    val pagerState = rememberPagerState(pageCount = { totalSteps })
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val haptics = LocalBitHaptics.current

    // User Configuration State
    var selectedProvider by remember { mutableStateOf(OnboardingProviders.LIST[0]) }
    var apiKeyText by remember { mutableStateOf("") }
    var selectedModel by remember { mutableStateOf(OnboardingProviders.LIST[0].defaultModel) }
    var showApiKey by remember { mutableStateOf(false) }

    // When provider changes, update default model
    LaunchedEffect(selectedProvider) {
        selectedModel = selectedProvider.defaultModel
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Bar with Skip (only on steps 0..4)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pagerState.currentPage < totalSteps - 1) {
                    TextButton(
                        onClick = {
                            haptics.selection()
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(totalSteps - 1)
                            }
                        }
                    ) {
                        Text(
                            text = "Skip",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color(0xFF9CA3AF)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.height(36.dp))
                }
            }

            // Horizontal Pager: 6 storyboard steps
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                when (page) {
                    0 -> StepWelcome()
                    1 -> StepByok()
                    2 -> StepSelectProvider(
                        current = selectedProvider,
                        onSelect = { selectedProvider = it }
                    )
                    3 -> StepApiKey(
                        provider = selectedProvider,
                        apiKey = apiKeyText,
                        onKeyChange = { apiKeyText = it },
                        showKey = showApiKey,
                        onToggleShowKey = { showApiKey = !showApiKey }
                    )
                    4 -> StepChooseModel(
                        provider = selectedProvider,
                        selectedModel = selectedModel,
                        onSelectModel = { selectedModel = it }
                    )
                    5 -> StepAllSet()
                }
            }

            // Bottom Section: Stepper Dots + Continue / Get Started Pill Button
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Stepper indicator dots
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(totalSteps) { index ->
                        val isSelected = pagerState.currentPage == index
                        val width by animateFloatAsState(
                            targetValue = if (isSelected) 24f else 8f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "dotWidth"
                        )
                        Box(
                            modifier = Modifier
                                .height(8.dp)
                                .width(width.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (isSelected) BrandGreen else Color(0xFF27272A)
                                )
                        )
                    }
                }

                // Mint Green Pill Button
                val isLastPage = pagerState.currentPage == totalSteps - 1
                Button(
                    onClick = {
                        haptics.pop()
                        if (isLastPage) {
                            coroutineScope.launch {
                                // Persist setup completion & register active model in database
                                withContext(Dispatchers.IO) {
                                    com.bit.data.TermsDataStore(context).acceptTerms()
                                    com.bit.data.SetupDataStore(context).completeSetup()

                                    if (apiKeyText.isNotBlank()) {
                                        val modelId = "api-${selectedProvider.name.lowercase()}"
                                        val model = com.bit.models.table_schema.Model(
                                            id = modelId,
                                            modelName = "$selectedModel (${selectedProvider.name})",
                                            modelPath = selectedProvider.defaultBaseUrl.trim(),
                                            pathType = com.bit.models.enums.PathType.FILE,
                                            providerType = com.bit.models.enums.ProviderType.API,
                                            fileSize = null,
                                            isActive = true
                                        )
                                        val loadingJson = org.json.JSONObject().apply {
                                            put("endpoint", selectedProvider.defaultBaseUrl.trim())
                                            put("model", selectedModel.trim())
                                            put("stream", true)
                                            put("authHeader", apiKeyText.trim())
                                        }.toString()

                                        val config = com.bit.models.table_schema.ModelConfig(
                                            modelId = modelId,
                                            modelLoadingParams = loadingJson,
                                            modelInferenceParams = "{}"
                                        )
                                        runCatching {
                                            val repo = com.bit.di.AppContainer.getModelRepository()
                                            repo.insertModel(model)
                                            repo.insertConfig(config)
                                            val appSettings = com.bit.data.AppSettingsDataStore(context)
                                            appSettings.saveLastModelId(modelId)
                                            appSettings.savePerformanceMode(com.bit.global.PerformanceMode.PERFORMANCE)
                                        }
                                    }
                                }
                                onFinished()
                            }
                        } else {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(27.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BrandGreen,
                        contentColor = Color.Black
                    )
                ) {
                    Text(
                        text = if (isLastPage) "Get Started" else "Continue",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 1: Welcome to BIT
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun StepWelcome() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        InteractiveBitBot(
            expression = BitExpression.Happy,
            modifier = Modifier.size(118.dp),
            bodyColor = Color.White
        )

        Spacer(modifier = Modifier.height(36.dp))

        Text(
            text = "Welcome to BIT",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp
            ),
            color = Color.White,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "A sovereign AI platform that gives back your data sovereignty and freedom.",
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.sp,
                lineHeight = 22.sp
            ),
            color = Color(0xFF9CA3AF),
            textAlign = TextAlign.Center
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 2: Bring Your Own Key
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun StepByok() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier.size(110.dp),
            shape = CircleShape,
            color = CardBg,
            border = BorderStroke(1.dp, Color(0xFF27272A))
        ) {
            Box(contentAlignment = Alignment.Center) {
                InteractiveBitBot(
                    expression = BitExpression.Excited,
                    modifier = Modifier.size(80.dp),
                    bodyColor = Color.White
                )
            }
        }

        Spacer(modifier = Modifier.height(36.dp))

        Text(
            text = "Bring Your Own Key",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp
            ),
            color = Color.White,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "Set up your API keys or run GGUF models locally to unlock full private intelligence with zero external tracking.",
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.sp,
                lineHeight = 22.sp
            ),
            color = Color(0xFF9CA3AF),
            textAlign = TextAlign.Center
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 3: Select Provider
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun StepSelectProvider(
    current: OnboardingProvider,
    onSelect: (OnboardingProvider) -> Unit
) {
    val haptics = LocalBitHaptics.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Select Provider",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = Color.White
        )
        Text(
            text = "Choose an AI provider to get started",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF9CA3AF),
            modifier = Modifier.padding(top = 4.dp, bottom = 20.dp)
        )

        OnboardingProviders.LIST.forEach { provider ->
            val isSelected = provider.id == current.id
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp)
                    .clickable {
                        haptics.selection()
                        onSelect(provider)
                    },
                shape = RoundedCornerShape(14.dp),
                color = if (isSelected) Color(0xFF1E293B) else CardBg,
                border = BorderStroke(
                    1.dp,
                    if (isSelected) BrandGreen else Color(0xFF27272A)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = BrandGreen,
                            unselectedColor = Color(0xFF52525B)
                        )
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = provider.name,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White
                        )
                        Text(
                            text = provider.defaultModel,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF9CA3AF)
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 4: API Key Input
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun StepApiKey(
    provider: OnboardingProvider,
    apiKey: String,
    onKeyChange: (String) -> Unit,
    showKey: Boolean,
    onToggleShowKey: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Enter API Key",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = Color.White
        )
        Text(
            text = "Keys are securely encrypted and stored solely on your device.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF9CA3AF),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp, bottom = 24.dp)
        )

        OutlinedTextField(
            value = apiKey,
            onValueChange = onKeyChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("API Key (${provider.name})") },
            placeholder = { Text(provider.keyHint) },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            ),
            trailingIcon = {
                IconButton(onClick = onToggleShowKey) {
                    Icon(
                        imageVector = if (showKey) TnIcons.EyeOff else TnIcons.Eye,
                        contentDescription = if (showKey) "Hide key" else "Show key",
                        tint = Color(0xFF9CA3AF)
                    )
                }
            },
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = BrandGreen,
                unfocusedBorderColor = Color(0xFF27272A),
                focusedContainerColor = CardBg,
                unfocusedContainerColor = CardBg,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedLabelColor = BrandGreen,
                unfocusedLabelColor = Color(0xFF9CA3AF)
            )
        )

        Spacer(modifier = Modifier.height(14.dp))

        TextButton(
            onClick = {
                try {
                    val intent = android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(provider.keyUrl)
                    )
                    context.startActivity(intent)
                } catch (_: Exception) {}
            }
        ) {
            Text(
                text = "Get an API key from ${provider.name} ↗",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = BrandGreen
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 5: Choose Your Model
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun StepChooseModel(
    provider: OnboardingProvider,
    selectedModel: String,
    onSelectModel: (String) -> Unit
) {
    val haptics = LocalBitHaptics.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "Choose Your Model",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = Color.White
        )
        Text(
            text = "Connect to AI providers or run models locally with BIT",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF9CA3AF),
            modifier = Modifier.padding(top = 4.dp, bottom = 24.dp)
        )

        provider.defaultModels.forEach { modelName ->
            val isSelected = modelName == selectedModel
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp)
                    .clickable {
                        haptics.selection()
                        onSelectModel(modelName)
                    },
                shape = RoundedCornerShape(14.dp),
                color = if (isSelected) Color(0xFF1E293B) else CardBg,
                border = BorderStroke(
                    1.dp,
                    if (isSelected) BrandGreen else Color(0xFF27272A)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = BrandGreen,
                            unselectedColor = Color(0xFF52525B)
                        )
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = modelName,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        ),
                        color = Color.White
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 6: You're All Set!
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun StepAllSet() {
    val checkScale = remember { Animatable(0.4f) }

    LaunchedEffect(Unit) {
        checkScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = 0.55f,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier
                .size(108.dp)
                .scale(checkScale.value),
            shape = CircleShape,
            color = Color.White
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = TnIcons.Check,
                    contentDescription = "Success",
                    tint = Color.Black,
                    modifier = Modifier.size(54.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(36.dp))

        Text(
            text = "You're All Set!",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp
            ),
            color = Color.White,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "Start chatting with full control over your data, models, and sovereign intelligence.",
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.sp,
                lineHeight = 22.sp
            ),
            color = Color(0xFF9CA3AF),
            textAlign = TextAlign.Center
        )
    }
}
