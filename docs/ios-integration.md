---
type: Guide
title: iOS integration
description: Observe state and effects from Swift, through the Objective-C framework or Kotlin's Swift export, and manage the ViewModel lifecycle.
tags: [ios, swift, swiftui, uikit, lifecycle, swift-export]
status: stable
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-10T14:33:32Z }
sources:
  - id: viewmodel-src
    resource: https://github.com/apegroup/revolver/blob/main/revolver/src/commonMain/kotlin/com/umain/revolver/RevolverViewModel.kt
    title: RevolverViewModel
  - id: ios-flow-observer
    resource: https://github.com/apegroup/revolver/blob/main/revolver/src/iosMain/kotlin/com/umain/revolver/flow/FlowObserver.kt
    title: iOS FlowObserver
  - id: ios-disposable
    resource: https://github.com/apegroup/revolver/blob/main/revolver/src/iosMain/kotlin/com/umain/revolver/flow/DisposableHandle.kt
    title: iOS DisposableHandle
  - id: ios-base-viewmodel
    resource: https://github.com/apegroup/revolver/blob/main/revolver/src/iosMain/kotlin/com/umain/revolver/BaseViewModel.kt
    title: iOS BaseViewModel
---

# iOS integration

Every ViewModel makes `state`, `effect` and `emit` public with its own types:[^viewmodel-src]

```kotlin
class SearchViewModel(
    private val repository: SearchRepository,
) : RevolverViewModel<SearchEvent, SearchState, SearchEffect>(SearchState.Idle) {
    public override val state: StateFlow<SearchState> get() = super.state
    public override val effect: SharedFlow<SearchEffect> get() = super.effect
    public override fun emit(event: SearchEvent) = super.emit(event)
}
```

How Swift reads them depends on how the app links the library: through an Objective-C framework, or through Kotlin's [Swift export](https://kotlinlang.org/docs/native-swift-export.html).

## Lifecycle

On Android the ViewModel scope is cancelled in `onCleared()`. iOS has no equivalent, so call `viewModel.dispose()` when the owner goes away. Otherwise the scope and its coroutines keep running.[^ios-base-viewmodel]

## Objective-C framework

The Objective-C API drops the type parameters of interfaces, so `state` and `effect` reach Swift as untyped `StateFlow` and `SharedFlow`. Observe them with `FlowObserver`, whose own type parameter gives the values their type back. `watch` collects on `Dispatchers.Main` and returns a `DisposableHandle`.[^ios-flow-observer] Each observation runs in its own scope, so `viewModel.dispose()` does not stop it: always dispose the handle.

```swift
let handle = FlowObserver<SearchState>(flow: viewModel.state).watch { state in
    render(state)
}

handle.dispose()
```

`FlowObserver` is in the framework's header only when the framework exports Revolver, as Kotlin leaves out dependency classes that no exported API refers to:

```kotlin
iosTarget.binaries.framework {
    export("com.umain:revolver:<version>")
}
```

Combine handles with `+` to dispose several at once:[^ios-disposable]

```swift
let handles = stateHandle + effectHandle
handles.dispose()
```

### SwiftUI: an `ObservableObject` wrapper

```swift
import SwiftUI
import shared // your KMP framework

final class SearchObservableViewModel: ObservableObject {
    @Published private(set) var state: SearchState = SearchState.Idle.shared
    var onNavigate: ((String) -> Void)?

    private let viewModel: SearchViewModel
    private var handles: DisposableHandle?

    init(repository: SearchRepository) {
        viewModel = SearchViewModel(repository: repository)

        let stateHandle = FlowObserver<SearchState>(flow: viewModel.state).watch { [weak self] state in
            self?.state = state
        }
        let effectHandle = FlowObserver<SearchEffect>(flow: viewModel.effect).watch { [weak self] effect in
            if let nav = effect as? SearchEffect.NavigateToDetail {
                self?.onNavigate?(nav.id)
            }
        }
        handles = stateHandle + effectHandle
    }

    func search(_ query: String) {
        viewModel.emit(event: SearchEvent.QueryChanged(query: query))
    }

    deinit {
        handles?.dispose()
        viewModel.dispose()
    }
}

struct SearchView: View {
    @StateObject private var model = SearchObservableViewModel(repository: SearchRepositoryImpl())

    var body: some View {
        switch model.state {
        case is SearchState.Loading:
            ProgressView()
        case let results as SearchState.Results:
            List(results.items, id: \.self) { Text($0) }
        case let error as SearchState.Error:
            Text(error.message)
        default:
            EmptyView()
        }
    }
}
```

Kotlin `object` declarations are accessed through `.shared` in Swift, for example `SearchState.Idle.shared`. Keep effects out of `@Published` properties so they are handled once and not re-rendered.

### UIKit

Observe in `viewDidLoad`. `watch` already delivers on the main thread:

```swift
final class SearchViewController: UIViewController {
    private let viewModel = SearchViewModel(repository: SearchRepositoryImpl())
    private var stateHandle: DisposableHandle?

    override func viewDidLoad() {
        super.viewDidLoad()
        stateHandle = FlowObserver<SearchState>(flow: viewModel.state).watch { [weak self] state in
            self?.render(state)
        }
    }

    deinit {
        stateHandle?.dispose()
        viewModel.dispose()
    }
}
```

## Swift export

Swift export erases the type parameters of generic classes and leaves out protected members, so Swift sees only each ViewModel's typed overrides. Flows are `AsyncSequence`s, and a sealed class gets `sealedType()` for an exhaustive `switch`:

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

`state` and `effect` are plain `StateFlow` and `SharedFlow`, not Revolver's `CStateFlow` and `CSharedFlow`: Swift export does not make the Swift classes of those wrappers conform to Swift's flow protocols, so a typed property returning one fails a cast at run time.

## Summary

| Task | Objective-C framework | Swift export |
|---|---|---|
| Observe state | `FlowObserver<MyState>(flow: viewModel.state).watch { }` | `for try await s in viewModel.state.asAsyncSequence() { }` |
| Read the current state | `viewModel.state.value as! MyState` | `viewModel.state.value` |
| Observe effects | `FlowObserver<MyEffect>(flow: viewModel.effect).watch { }` | `for try await e in viewModel.effect.asAsyncSequence() { }` |
| Send an event | `viewModel.emit(event: MyEvent.Action.shared)` | `viewModel.emit(event: MyEvent.Action.shared)` |
| Stop observing | `handle.dispose()` (`viewModel.dispose()` does not stop it) | cancel the `Task` |
| Release the ViewModel | `viewModel.dispose()` in `deinit` | `viewModel.dispose()` in `deinit` |

[^viewmodel-src]: RevolverViewModel
[^ios-flow-observer]: iOS FlowObserver
[^ios-disposable]: iOS DisposableHandle
[^ios-base-viewmodel]: iOS BaseViewModel
