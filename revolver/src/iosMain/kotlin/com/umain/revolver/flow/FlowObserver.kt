package com.umain.revolver.flow

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Observes a [Flow] from Swift when the app uses the Objective-C framework, for example a
 * ViewModel's `state` or `effect`. The class type parameter keeps the element type in Swift:
 *
 * ```swift
 * let handle = FlowObserver<SearchState>(flow: viewModel.state).watch { state in
 *     render(state)
 * }
 * // later:
 * handle.dispose()
 * ```
 *
 * Apps that use Kotlin's Swift export iterate flows as `AsyncSequence`s instead.
 *
 * @param T the element type of [flow].
 */
class FlowObserver<T : Any>(private val flow: Flow<T>) {

    /**
     * Collects [flow] on the main dispatcher and passes each value to [onNext]. Returns a
     * [DisposableHandle] that **must** be disposed when the observer is no longer needed.
     */
    fun watch(onNext: (T) -> Unit): DisposableHandle {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope.launch { flow.collect { onNext(it) } }
        return DisposableHandle { scope.cancel() }
    }
}
