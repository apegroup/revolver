---
type: API Reference
title: API reference
description: Every public type and function in com.umain.revolver and com.umain.revolver.flow.
tags: [api, reference, kotlin]
resource: https://github.com/apegroup/revolver/tree/main/revolver/src
status: stable
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-11T11:36:16Z }
sources:
  - id: common-src
    resource: https://github.com/apegroup/revolver/tree/main/revolver/src/commonMain/kotlin/com/umain/revolver
    title: commonMain sources
  - id: ios-src
    resource: https://github.com/apegroup/revolver/tree/main/revolver/src/iosMain/kotlin/com/umain/revolver
    title: iosMain sources
---

# API reference

Core types are in `com.umain.revolver`. Flow wrappers are in `com.umain.revolver.flow`.[^common-src]

## Marker interfaces

```kotlin
interface RevolverEvent
interface RevolverState
interface RevolverEffect
```

Implement each one with a sealed class. See [Core concepts](concepts.md).

## Handler types

```kotlin
typealias StateEmitter<STATE> = (state: STATE) -> Unit
typealias EffectEmitter<EFFECT> = (effect: EFFECT) -> Unit

interface Emitter<STATE, EFFECT> {
    val state: StateEmitter<STATE>   // sets the current state immediately
    val effect: EffectEmitter<EFFECT> // delivers a one-shot effect asynchronously
}

typealias EventHandler<EVENT, STATE, EFFECT> = suspend (event: EVENT, emit: Emitter<STATE, EFFECT>) -> Unit
typealias ErrorHandler<ERROR, STATE, EFFECT> = suspend (error: ERROR, emit: Emitter<STATE, EFFECT>) -> Unit
```

## `RevolverViewModelInterface<EVENT, STATE, EFFECT>`

The public contract of a ViewModel. Code that uses a ViewModel can depend on this interface instead of the concrete class.

| Member | Type | Description |
|---|---|---|
| `state` | `CStateFlow<STATE>` | Current state. Always holds a value. |
| `effect` | `CSharedFlow<EFFECT>` | One-shot effects. Not replayed. |
| `emit(event)` | `(EVENT) -> Unit` | Queues an event for processing. |

## `RevolverViewModel<EVENT, STATE, EFFECT>(initialState: STATE)`

`open class`. It implements `RevolverViewModelInterface` and extends `BaseViewModel`.

| Function | Behaviour |
|---|---|
| `addEventHandler<T : EVENT>(handler: EventHandler<T, STATE, EFFECT>)` | Registers the handler for event type `T`. Throws `IllegalStateException` if `T` already has a handler. |
| `addErrorHandler<ERROR : Throwable>(handler: ErrorHandler<ERROR, STATE, EFFECT>)` | Registers a handler for exceptions of type `ERROR`. Handlers are tried in registration order, and the first match wins. Throws `IllegalStateException` if `ERROR` already has a handler. |
| `addErrorHandler<ERROR : Throwable>(errorHandler: RevolverErrorHandler<STATE, EFFECT, ERROR>)` | Same as above, for a reusable handler object. |
| `emit(event: EVENT)` | Puts the event on a 64-slot buffered channel. Events are handled one at a time, in order. Throws `IllegalStateException` if the channel can't accept the event. |

`internalEventHandler` and `internalErrorHandler` are public only because the inline functions above call them. Don't call them directly.

## `RevolverErrorHandler<STATE, EFFECT, ERROR>`

```kotlin
interface RevolverErrorHandler<STATE, EFFECT, ERROR> {
    suspend fun handleError(error: ERROR, emit: Emitter<STATE, EFFECT>)
}
```

The parameter is named `error` because Kotlin's Swift export adds its own `exception` parameter to the bridge of every suspend function, and a parameter with the same name stops that bridge from compiling.

## `RevolverDefaultErrorHandler<STATE, EFFECT>(genericErrorState: STATE)`

A `RevolverErrorHandler` for `Throwable`. It logs the exception through Napier at error level and emits `genericErrorState`.

## `BaseViewModel`

`expect open class` that provides `viewModelScope: CoroutineScope`, running on `Dispatchers.Main`.

| Platform | Lifecycle |
|---|---|
| Android | Extends AndroidX `ViewModel`. The scope is cancelled in `onCleared()`. |
| iOS | Call `dispose()` to cancel the scope.[^ios-src] |

## Flow wrappers

| Type | Wraps | Exposed as |
|---|---|---|
| `CFlow<T : Any>(flow, coroutineScope)` | `Flow<T>` | — |
| `CSharedFlow<T : Any>(flow, coroutineScope)` | `SharedFlow<T>` | `effect` |
| `CStateFlow<T : Any>(flow, coroutineScope)` | `StateFlow<T>` | `state` |

Extension builders: `Flow<T>.cFlow()`, `SharedFlow<T>.cSharedFlow()` and `StateFlow<T>.cStateFlow()`. Each takes an optional `coroutineScope`, which defaults to `GlobalScope`.

On Android the wrappers just delegate to the wrapped flow. On iOS they add:

| Member | Description |
|---|---|
| `watch(onNext: (T) -> Unit): DisposableHandle` | Collects on `Dispatchers.Main` in the wrapper's scope. |
| `interface DisposableHandle : kotlinx.coroutines.DisposableHandle` | `dispose()` cancels the observation. |
| `operator fun DisposableHandle.plus(other)` | Returns a handle that disposes both. |

See [iOS integration](ios-integration.md) for usage.

## `revolver-ksp`

A KSP processor, `com.umain:revolver-ksp`, for apps that call ViewModels through Kotlin's Swift export. For every public class that extends `RevolverViewModel` directly, it writes Kotlin extensions typed with the class's own type arguments, and optionally a Swift file. See [iOS integration](ios-integration.md#swift-export).

| Generated | Reaches Swift as |
|---|---|
| `val <ViewModel>.state: StateFlow<STATE>` | `getState(viewModel)` |
| `val <ViewModel>.effect: SharedFlow<EFFECT>` | `getEffect(viewModel)` |
| `fun <ViewModel>.emit(event: EVENT)` | `emit(viewModel, event:)` |
| with `revolver.swiftProtocol`: `extension <ViewModel>: <protocol>` | `typedState`, `typedEffect` and `send(_:)` members |

The extensions carry `@ShouldRefineInSwift`, so an Objective-C framework built from the same code shows them only as `swift_private` members. In Kotlin, the ViewModel's own members shadow them.

| Option | Default | Meaning |
|---|---|---|
| `revolver.viewModelBase` | `com.umain.revolver.RevolverViewModel` | The base class whose direct subclasses get extensions |
| `revolver.swiftProtocol` | none | The Swift protocol the generated Swift file conforms each ViewModel to; no Swift file without it |
| `revolver.swiftQualifier` | `ExportedKotlinPackages.{package}` | How Swift names a Kotlin package's types and functions; `{package}` is the Kotlin package |
| `revolver.swiftFileName` | `RevolverViewModels` | The Swift file's name; make it unique per module when several modules' files share one Swift target |
| `revolver.swiftImports` | none | Comma-separated Swift modules the file imports, such as the module that declares the ViewModels |

[^common-src]: commonMain sources
[^ios-src]: iosMain sources
