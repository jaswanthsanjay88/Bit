---
name: android-compose
description: Modern Jetpack Compose architecture, unidirectional data flow, recomposition optimization, and Material 3 design tokens.
category: mobile
---

# Android Jetpack Compose Development Guide

## When to Use
- Implementing UI components, screens, dialogs, or sheets in Kotlin using Jetpack Compose.
- Refactoring legacy Android View-based layouts to declarative Compose.
- Diagnosing and fixing recomposition performance bottlenecks, lag, or UI flickering.
- Adhering to Material 3 design systems, dynamic theming, and accessibility standards.

## When NOT to Use
- Writing low-level NDK/JNI graphics pipelines or OpenGL ES shaders (use `native-cpp-jni`).
- Shell scripts or building pure backend CLI tools without an Android UI framework.
- Modifying non-UI Room DAOs or pure database schemas without UI state binding.

## Step-by-Step Procedure
1. **Model Immutable State**:
   - Define a single immutable `data class <Feature>UiState` representing all view state.
   - Use `ImmutableList` or standard `List` treated as read-only. Avoid exposing `MutableState<T>` directly outside ViewModels.
2. **State Hoisting & Unidirectional Data Flow**:
   - The ViewModel owns and exposes `StateFlow<UiState>`.
   - The Composable receives `state: UiState` and lambda callbacks for events (e.g., `onAction: (Action) -> Unit`).
   - Collect state in UI using `collectAsStateWithLifecycle()` to prevent background leaks during lifecycle pauses.
3. **Recomposition Guardrails**:
   - Annotate data classes with `@Immutable` or `@Stable` when containing complex objects.
   - Wrap expensive allocations (e.g., `Regex`, `SimpleDateFormat`, heavy computations) in `remember(key) { ... }`.
   - Use `derivedStateOf` only when state changes frequently (e.g., scroll offset) but the target calculation changes infrequently.
4. **Layout & Modifiers**:
   - Order modifiers correctly: sizing/padding before background/clickable to maintain touch bounds.
   - Provide explicit content descriptions or `semantics { heading() }` for screen readers and accessibility.
   - Adopt semantic `MaterialTheme.colorScheme` and `MaterialTheme.typography` rather than hardcoded dimensions or colors.
5. **Preview & Testing**:
   - Write `@Preview` composables with mock data.
   - Create Compose UI unit tests using `createComposeRule()` or `runComposeUiTest`.

## Common Pitfalls
- **State Reading in Composition**: Reading a high-frequency mutable state directly in layout scopes triggers whole-screen recomposition. Prefer lambda modifiers like `Modifier.offset { IntOffset(x, y) }`.
- **Side-Effects in Body**: Never call ViewModel mutation methods or network requests directly inside Composable functions. Always wrap side-effects in `LaunchedEffect` or `DisposableEffect`.
- **Remembering State in Lazy Lists**: Never use `rememberSaveable` inside lazy item keys without scoping to item identity.

## Verification Step
Run the Compose layout tests and verify with zero recomposition loops:
```bash
./gradlew :app:testDebugUnitTest --tests "*Compose*"
```
Confirm the UI renders cleanly with zero skipped frames in logcat (`adb logcat -s Choreographer:V`).
