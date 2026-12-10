---
type: Guide
title: Migrating to 2.0
description: Move an app from Revolver 1.x to 2.0, covering typed ViewModel members, the removed interface, the error handler rename and observing state from Swift.
tags: [migration, upgrade, breaking-change, ios, swift-export]
status: stable
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-10T14:38:15Z }
sources:
  - id: viewmodel-src
    resource: https://github.com/apegroup/revolver/blob/main/revolver/src/commonMain/kotlin/com/umain/revolver/RevolverViewModel.kt
    title: RevolverViewModel
  - id: error-handler-src
    resource: https://github.com/apegroup/revolver/blob/main/revolver/src/commonMain/kotlin/com/umain/revolver/RevolverErrorHandler.kt
    title: RevolverErrorHandler
  - id: flow-observer-src
    resource: https://github.com/apegroup/revolver/blob/main/revolver/src/iosMain/kotlin/com/umain/revolver/flow/FlowObserver.kt
    title: iOS FlowObserver
---

# Migrating to 2.0

Revolver 2.0 gives every ViewModel a typed `state`, `effect` and `emit` that read the same from Kotlin, from an Objective-C framework and from Kotlin's [Swift export](https://kotlinlang.org/docs/native-swift-export.html). The cost is three lines in each ViewModel. Most apps need the steps below in this order; skip the ones that don't apply.

## What changed

| Area | 1.x | 2.0 |
|---|---|---|
| `RevolverViewModel.state` | public `CStateFlow<STATE>` | protected `StateFlow<STATE>` |
| `RevolverViewModel.effect` | public `CSharedFlow<EFFECT>` | protected `SharedFlow<EFFECT>` |
| `RevolverViewModel.emit(event)` | public | protected |
| `RevolverViewModelInterface` | the ViewModel's public contract | removed |
| `RevolverErrorHandler.handleError` | `handleError(exception, emit)` | `handleError(error, emit)` |
| Observing from Swift (Objective-C framework) | `viewModel.state.watch { }`, stopped by `viewModel.dispose()` | `FlowObserver<State>(flow: viewModel.state).watch { }`, stopped only by its handle |

Swift export erases the type parameters of generic classes. In 1.x, a ViewModel's whole API came from the generic base class, so under Swift export every state and effect reached Swift untyped. In 2.0 the base class keeps these members protected, which Swift export leaves out, and each ViewModel publishes its own typed versions.[^viewmodel-src]

## 1. Update the dependency

```kotlin
implementation("com.umain:revolver:2.0.0")
```

## 2. Publish `state`, `effect` and `emit` in every ViewModel

Add three overrides with the ViewModel's own types:

```kotlin
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

class SearchViewModel(
    private val repository: SearchRepository,
) : RevolverViewModel<SearchEvent, SearchState, SearchEffect>(SearchState.Idle) {
    public override val state: StateFlow<SearchState> get() = super.state
    public override val effect: SharedFlow<SearchEffect> get() = super.effect
    public override fun emit(event: SearchEvent) = super.emit(event)

    init {
        addEventHandler<SearchEvent.QueryChanged>(::onQueryChanged)
    }
}
```

Write `public override`, not `override`. An override of a protected member stays protected unless it says otherwise, and callers then can't reach it.

A ViewModel without the overrides still compiles, but nothing outside it can read its state or send it events. The compiler points at every such call site, which makes missing overrides easy to find.

Event and error handlers, `addEventHandler`, `addErrorHandler` and the `Emitter` don't change.

## 3. Update callers that named the flow types

`state` and `effect` are now plain `StateFlow` and `SharedFlow`. Code that reads them keeps working: `.value`, `collect`, `collectAsState()` and Turbine's `test { }` all behave as before.

Change only declarations that named the old wrapper types:

```kotlin
// 1.x
val flow: CStateFlow<SearchState> = viewModel.state

// 2.0
val flow: StateFlow<SearchState> = viewModel.state
```

`CFlow`, `CSharedFlow` and `CStateFlow` still exist for your own flows outside ViewModels.

## 4. Replace `RevolverViewModelInterface`

The interface is gone, because public generic members are exactly what Swift export can't type. Depend on the concrete ViewModel instead.

Kotlin code that needs one type for several ViewModels, such as a shared Compose helper, can declare its own interface and implement it alongside the overrides:

```kotlin
interface ScreenViewModel<EVENT, STATE, EFFECT> {
    val state: StateFlow<STATE>
    val effect: SharedFlow<EFFECT>
    fun emit(event: EVENT)
}

class SearchViewModel(
    private val repository: SearchRepository,
) : RevolverViewModel<SearchEvent, SearchState, SearchEffect>(SearchState.Idle),
    ScreenViewModel<SearchEvent, SearchState, SearchEffect> {
    public override val state: StateFlow<SearchState> get() = super.state
    public override val effect: SharedFlow<SearchEffect> get() = super.effect
    public override fun emit(event: SearchEvent) = super.emit(event)
}
```

If the app uses Swift export, keep such an interface `internal` or out of the exported modules: Swift export erases a public generic interface the same way, and Swift would see its members a second time, untyped.

## 5. Rename the `handleError` parameter

`RevolverErrorHandler.handleError` and the `ErrorHandler` typealias name their first parameter `error` instead of `exception`.[^error-handler-src] Kotlin's Swift export adds its own `exception` parameter to the bridge of every suspend function, and the clash stopped that bridge from compiling.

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

## 6. Update tests

Tests that call `viewModel.state.test { }`, `viewModel.effect.test { }` or `viewModel.emit(...)` keep working once the ViewModel has its overrides. A test double that extends `RevolverViewModel` needs the same three overrides.

## 7. iOS through an Objective-C framework

The Objective-C API keeps the type parameters of classes but drops those of interfaces. `state` and `effect` are now interfaces, so they reach Swift untyped, and `watch` is no longer a member of them.

Export Revolver from the framework, so that `FlowObserver` is in its header:

```kotlin
iosTarget.binaries.framework {
    export("com.umain:revolver:2.0.0")
}
```

If Revolver wasn't exported before, its Swift names lose their module prefix, for example `RevolverDisposableHandle` becomes `DisposableHandle` and `RevolverCFlow` becomes `CFlow`.

Observe with `FlowObserver`, whose type parameter gives values their type back:[^flow-observer-src]

```swift
// 1.x
let handle = viewModel.state.watch { state in render(state) }

// 2.0
let handle = FlowObserver<SearchState>(flow: viewModel.state).watch { state in render(state) }
```

In 1.x, `watch` ran in the ViewModel's scope, so `viewModel.dispose()` also stopped it. A `FlowObserver` observation runs in its own scope and keeps going until its handle is disposed. Dispose every handle, for example in `deinit`, even where the code used to rely on `viewModel.dispose()`.

Read the current state with a cast:

```swift
let current = viewModel.state.value as! SearchState
```

`emit(event:)` and `dispose()` don't change.

A Swift wrapper that was generic over `RevolverViewModel<Event, State, Effect>` can't read `state` through the base class any more. Give it a protocol that each ViewModel adopts, naming its state and effect types:

```swift
protocol RevolverScreen: AnyObject {
    associatedtype Event: AnyObject
    associatedtype State: AnyObject
    associatedtype Effect: AnyObject
    var state: any Kotlinx_coroutines_coreStateFlow { get }
    var effect: any Kotlinx_coroutines_coreSharedFlow { get }
    func emit(event: Event)
}

extension SearchViewModel: RevolverScreen {
    typealias State = SearchState
    typealias Effect = SearchEffect
}

final class ScreenModel<Event: AnyObject, State: AnyObject, Effect: AnyObject> {
    private let currentState: () -> State
    private let send: (Event) -> Void

    init<VM: RevolverScreen>(_ viewModel: VM) where VM.Event == Event, VM.State == State, VM.Effect == Effect {
        currentState = { viewModel.state.value as! State }
        send = { viewModel.emit(event: $0) }
    }

    var state: State { currentState() }
    func emit(event: Event) { send(event) }
}
```

Because the protocol names `State` and `Effect`, call sites like `ScreenModel(viewModel)` still infer all three types.

## 8. iOS through Swift export

Nothing to migrate from 1.x, which Swift export could not type. With 2.0, each ViewModel's overrides reach Swift with their types, and nothing else of `RevolverViewModel` does apart from `dispose()`:

```swift
viewModel.emit(event: SearchEvent.QueryChanged(query: "fries"))

switch viewModel.state.value.sealedType() {
case .results(let results): render(results.value.items)
default: break
}

for try await effect in viewModel.effect.asAsyncSequence() {
    handle(effect)
}

viewModel.dispose()
```

A wrapper that is generic over several ViewModels uses a protocol whose types Swift infers from the typed members, so each ViewModel adopts it in one line:

```swift
protocol RevolverScreen: AnyObject {
    associatedtype Event
    associatedtype State
    associatedtype Effect
    var state: any KotlinTypedStateFlow<State> { get }
    var effect: any KotlinTypedSharedFlow<Effect> { get }
    func emit(event: Event)
}

extension SearchViewModel: RevolverScreen {}
```

See [iOS integration](ios-integration.md) for both setups in full.

## Checklist

- [ ] Dependency on `com.umain:revolver:2.0.0`
- [ ] Every ViewModel has `public override` `state`, `effect` and `emit` with its own types
- [ ] No declarations of type `CStateFlow`/`CSharedFlow` for a ViewModel's `state` or `effect`
- [ ] No references to `RevolverViewModelInterface`
- [ ] `handleError` implementations and named-argument calls use `error`
- [ ] Test doubles that extend `RevolverViewModel` have the overrides
- [ ] Objective-C framework: Revolver exported, `watch` calls replaced by `FlowObserver`, every handle disposed, renamed Swift types updated
- [ ] Generic Swift wrappers use a protocol that each ViewModel adopts

[^viewmodel-src]: RevolverViewModel
[^error-handler-src]: RevolverErrorHandler
[^flow-observer-src]: iOS FlowObserver
