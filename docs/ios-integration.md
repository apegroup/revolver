---
type: Guide
title: iOS integration
description: Observe state and effects from Swift with watch, give Kotlin's Swift export typed ViewModels with revolver-ksp, and manage the ViewModel lifecycle.
tags: [ios, swift, swiftui, uikit, lifecycle, swift-export, ksp]
status: stable
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-11T11:36:16Z }
sources:
  - id: revolver-ksp-src
    resource: https://github.com/apegroup/revolver/blob/main/revolver-ksp/src/main/kotlin/com/umain/revolver/ksp/RevolverSwiftExportProcessor.kt
    title: revolver-ksp processor
  - id: ios-cflow
    resource: https://github.com/apegroup/revolver/blob/main/revolver/src/iosMain/kotlin/com/umain/revolver/flow/CFlow.kt
    title: iOS CFlow with watch()
  - id: ios-disposable
    resource: https://github.com/apegroup/revolver/blob/main/revolver/src/iosMain/kotlin/com/umain/revolver/flow/DisposableHandle.kt
    title: iOS DisposableHandle
  - id: ios-base-viewmodel
    resource: https://github.com/apegroup/revolver/blob/main/revolver/src/iosMain/kotlin/com/umain/revolver/BaseViewModel.kt
    title: iOS BaseViewModel
---

# iOS integration

Kotlin `Flow` can't be collected directly from Swift. On iOS, `state` and `effect` are wrappers (`CStateFlow`, `CSharedFlow`, both subclasses of `CFlow`) that add a `watch(onNext:)` method.

## Observing a flow

`watch` starts collecting on `Dispatchers.Main` and returns a `DisposableHandle`.[^ios-cflow] Call `dispose()` on the handle to stop observing:

```swift
let handle = viewModel.state.watch { state in
    render(state)
}

handle.dispose()
```

Combine handles with `+` to dispose several at once:[^ios-disposable]

```swift
let handles = stateHandle + effectHandle
handles.dispose()
```

## Lifecycle

On Android the ViewModel scope is cancelled in `onCleared()`. iOS has no equivalent, so call `viewModel.dispose()` when the owner goes away. Otherwise the scope and its coroutines keep running.[^ios-base-viewmodel]

## SwiftUI: an `ObservableObject` wrapper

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

        let stateHandle = viewModel.state.watch { [weak self] state in
            self?.state = state
        }
        let effectHandle = viewModel.effect.watch { [weak self] effect in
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

## UIKit

Observe in `viewDidLoad`. `watch` already delivers on the main thread:

```swift
final class SearchViewController: UIViewController {
    private let viewModel = SearchViewModel(repository: SearchRepositoryImpl())
    private var stateHandle: DisposableHandle?

    override func viewDidLoad() {
        super.viewDidLoad()
        stateHandle = viewModel.state.watch { [weak self] state in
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

Kotlin's [Swift export](https://kotlinlang.org/docs/native-swift-export.html) calls Kotlin from Swift directly, without an Objective-C framework. It erases the type parameters of generic classes, so a ViewModel's `state`, `effect` and `emit` reach Swift untyped. The `revolver-ksp` processor gives them back their types, with no code in the ViewModels.[^revolver-ksp-src]

Apply it to the iOS targets of every module that declares ViewModels:

```kotlin
plugins {
    id("com.google.devtools.ksp") version "<ksp version>"
}

dependencies {
    add("kspIosArm64", "com.umain:revolver-ksp:2.0.0")
    add("kspIosSimulatorArm64", "com.umain:revolver-ksp:2.0.0")
}
```

For each public ViewModel it writes Kotlin extensions that Swift export bridges as typed functions:

```swift
let initial: SearchState = getState(viewModel).value

emit(viewModel, event: SearchEvent.QueryChanged(query: "fries"))

switch getState(viewModel).value.sealedType() {
case .results(let results): render(results.value.items)
default: break
}

for try await effect in getEffect(viewModel).asAsyncSequence() {
    handle(effect)
}

viewModel.dispose()
```

The functions sit in the namespace of the ViewModel's Kotlin package, such as `ExportedKotlinPackages.com.example.search`, unless the module's Swift export configuration flattens that package. `viewModel.state` stays available, untyped.

### One generic wrapper for every ViewModel

To write a single SwiftUI wrapper instead, declare a protocol once and let the processor conform every ViewModel to it:

```kotlin
ksp {
    arg("revolver.swiftProtocol", "RevolverScreen")
    arg("revolver.swiftImports", "Shared") // the Swift module that declares the ViewModels
    arg("revolver.swiftFileName", "SearchViewModels") // unique per module
}
```

```swift
public protocol RevolverScreen: AnyObject {
    associatedtype Event
    associatedtype State
    associatedtype Effect
    var typedState: any KotlinTypedStateFlow<State> { get }
    var typedEffect: any KotlinTypedSharedFlow<Effect> { get }
    func send(_ event: Event)
}

@MainActor
final class ScreenModel<ViewModel: RevolverScreen> {
    let viewModel: ViewModel
    init(_ viewModel: ViewModel) { self.viewModel = viewModel }

    var state: ViewModel.State { viewModel.typedState.value }
    func emit(_ event: ViewModel.Event) { viewModel.send(event) }
    func states() -> KotlinFlowSequence<ViewModel.State> { viewModel.typedState.asAsyncSequence() }
}

let model = ScreenModel(SearchViewModel(repository: repository))
```

KSP writes the Swift file to `build/generated/ksp/iosArm64/iosArm64Main/resources/swift/` (and the same under `iosSimulatorArm64`; the two are identical). Add one copy to the app, or to a Swift package target that can see the protocol and the exported modules.

### Objective-C frameworks built from the same code

The generated extensions also reach an Objective-C framework built from the same module. They are marked `@ShouldRefineInSwift`, so Swift sees them there only as hidden `swift_private` members, and `state`, `effect`, `emit(event:)` and `watch` work as above.

## Summary

| Task | Swift |
|---|---|
| Observe state | `viewModel.state.watch { }` |
| Observe effects | `viewModel.effect.watch { }` |
| Send an event | `viewModel.emit(event: MyEvent.Action.shared)` |
| Stop observing | `handle.dispose()` |
| Combine handles | `handle1 + handle2` |
| Release the ViewModel | `viewModel.dispose()` in `deinit` |

[^revolver-ksp-src]: revolver-ksp processor
[^ios-cflow]: iOS CFlow with watch()
[^ios-disposable]: iOS DisposableHandle
[^ios-base-viewmodel]: iOS BaseViewModel
