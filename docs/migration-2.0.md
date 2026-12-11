---
type: Guide
title: Migrating to 2.0
description: Move an app from Revolver 1.x to 2.0, covering the error handler rename and typed ViewModels under Kotlin's Swift export.
tags: [migration, upgrade, breaking-change, ios, swift-export, ksp]
status: stable
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-11T11:36:16Z }
sources:
  - id: error-handler-src
    resource: https://github.com/apegroup/revolver/blob/main/revolver/src/commonMain/kotlin/com/umain/revolver/RevolverErrorHandler.kt
    title: RevolverErrorHandler
  - id: revolver-ksp-src
    resource: https://github.com/apegroup/revolver/blob/main/revolver-ksp/src/main/kotlin/com/umain/revolver/ksp/RevolverSwiftExportProcessor.kt
    title: revolver-ksp processor
---

# Migrating to 2.0

Revolver 2.0 has one breaking change, the name of an error handler parameter, and one addition, `revolver-ksp`, for apps that call ViewModels through Kotlin's [Swift export](https://kotlinlang.org/docs/native-swift-export.html). ViewModels, `state`, `effect`, `emit` and `watch` don't change.

## What changed

| Area | 1.x | 2.0 |
|---|---|---|
| `RevolverErrorHandler.handleError` | `handleError(exception, emit)` | `handleError(error, emit)` |
| `ErrorHandler` typealias | `(exception: ERROR, emit) -> Unit` | `(error: ERROR, emit) -> Unit` |
| Swift export | ViewModels reach Swift untyped | `revolver-ksp` gives them back their types |

## 1. Update the dependency

```kotlin
implementation("com.umain:revolver:2.0.0")
```

## 2. Rename the `handleError` parameter

The first parameter of `RevolverErrorHandler.handleError`, and of the `ErrorHandler` typealias, is now `error`.[^error-handler-src] Kotlin's Swift export adds its own `exception` parameter to the bridge of every suspend function, and a parameter with the same name stopped Revolver's bridge from compiling.

```kotlin
// 1.x
override suspend fun handleError(exception: NetworkException, emit: Emitter<STATE, EFFECT>) {
    emit.state(offlineState)
}

// 2.0
override suspend fun handleError(error: NetworkException, emit: Emitter<STATE, EFFECT>) {
    emit.state(offlineState)
}
```

An implementation that keeps `exception` still compiles, with a warning that the parameter is named differently from the supertype's. Calls with a named argument must change: `handleError(exception = e, emit = emitter)` becomes `handleError(error = e, emit = emitter)`. Lambdas passed to `addErrorHandler` can name their parameters anything and don't change.

On iOS through an Objective-C framework, the selector of `handleError` changes from `handleError(exception:emit:completionHandler:)` to `handleError(error:emit:completionHandler:)`. Only Swift code that implements or calls `RevolverErrorHandler` directly is affected.

## 3. Swift export: add `revolver-ksp`

Skip this step if the app links Kotlin through an Objective-C framework.

Swift export erases the type parameters of generic classes, so every ViewModel's `state`, `effect` and `emit` reach Swift untyped. Apply the processor to the iOS targets of every module that declares ViewModels:[^revolver-ksp-src]

```kotlin
plugins {
    id("com.google.devtools.ksp") version "<ksp version>"
}

dependencies {
    add("kspIosArm64", "com.umain:revolver-ksp:2.0.0")
    add("kspIosSimulatorArm64", "com.umain:revolver-ksp:2.0.0")
}
```

It generates typed functions for every public class that extends `RevolverViewModel` directly, with no code in the ViewModels:

```swift
// before: untyped, with a cast
let state = viewModel.state.value as! SearchState

// after
let state: SearchState = getState(viewModel).value
emit(viewModel, event: SearchEvent.QueryChanged(query: "fries"))
for try await effect in getEffect(viewModel).asAsyncSequence() { handle(effect) }
```

A Swift wrapper that was generic over the ViewModel's types and cast its values can drop the casts: set `revolver.swiftProtocol`, and the processor also writes a Swift file that conforms every ViewModel to that protocol through typed members. [iOS integration](ios-integration.md#swift-export) shows the protocol and a wrapper.

A ViewModel that extends another ViewModel class, rather than `RevolverViewModel` itself, gets no functions.

## Checklist

- [ ] Dependency on `com.umain:revolver:2.0.0`
- [ ] `handleError` implementations and named-argument calls use `error`
- [ ] Swift code that implements or calls `RevolverErrorHandler` uses `handleError(error:emit:completionHandler:)`
- [ ] Swift export only: `revolver-ksp` applied to the iOS targets of every module with ViewModels, and the generated Swift file added to the app if `revolver.swiftProtocol` is set

[^error-handler-src]: RevolverErrorHandler
[^revolver-ksp-src]: revolver-ksp processor
