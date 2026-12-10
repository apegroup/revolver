package com.umain.revolver

import io.github.aakira.napier.Napier
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/**
 * Base class for all Revolver ViewModels. Extend this class, parameterise it with your sealed
 * [RevolverEvent], [RevolverState], and [RevolverEffect] types, then register handlers in `init`.
 *
 * ```kotlin
 * class ExampleViewModel : RevolverViewModel<ExampleEvent, ExampleState, ExampleEffect>(
 *     initialState = ExampleState.Loading,
 * ) {
 *     init {
 *         addEventHandler<ExampleEvent.Refresh>(::onRefresh)
 *         addErrorHandler(RevolverDefaultErrorHandler(ExampleState.Error("Oops")))
 *     }
 *
 *     private suspend fun onRefresh(
 *         event: ExampleEvent.Refresh,
 *         emit: Emitter<ExampleState, ExampleEffect>,
 *     ) {
 *         emit.state(ExampleState.Loading)
 *         emit.state(ExampleState.Loaded(fetchData()))
 *     }
 * }
 * ```
 *
 * [state], [effect] and [emit] are protected. Every ViewModel makes them public with its own types,
 * so callers on every platform get a typed API:
 *
 * ```kotlin
 * public override val state: StateFlow<ExampleState> get() = super.state
 * public override val effect: SharedFlow<ExampleEffect> get() = super.effect
 * public override fun emit(event: ExampleEvent) = super.emit(event)
 * ```
 *
 * Kotlin's Swift export erases the type parameters of generic classes and does not export protected
 * members, so Swift sees only these typed overrides. Public generic members here would reach Swift
 * a second time, untyped, under the same names.
 *
 * @param EVENT sealed class implementing [RevolverEvent].
 * @param STATE sealed class implementing [RevolverState].
 * @param EFFECT sealed class implementing [RevolverEffect].
 * @param initialState the state exposed by [state] before any event is processed.
 */
open class RevolverViewModel<EVENT : RevolverEvent, STATE : RevolverState, EFFECT : RevolverEffect>(
    initialState: STATE,
) : BaseViewModel() {

    private val eventHandlers = mutableMapOf<KClass<*>, EventHandler<EVENT, STATE, EFFECT>>()
    private val errorHandlers = mutableMapOf<KClass<*>, ErrorHandler<Throwable, STATE, EFFECT>>()

    private val events = Channel<EVENT>(Channel.BUFFERED).also {
        it.receiveAsFlow()
            .onEach(::mapEvent)
            .launchIn(viewModelScope)
    }

    private val _state = MutableStateFlow(initialState)
    private val _effect = MutableSharedFlow<EFFECT>()

    /**
     * The current view state. Always holds the last emitted [STATE] value.
     * Make it public in the ViewModel with its concrete state type, as shown on [RevolverViewModel].
     *
     * It is a plain read-only [StateFlow], not one of Revolver's flow wrappers: Swift export does not
     * make the Swift classes of those wrappers conform to Swift's flow protocols, so a typed property
     * returning one fails a cast at run time when Swift reads it.
     */
    protected open val state: StateFlow<STATE> = _state.asStateFlow()

    /**
     * One-shot side effects such as navigation or toasts. Each effect is delivered once per
     * active subscriber and is not replayed to late collectors.
     * Make it public in the ViewModel with its concrete effect type, as shown on [RevolverViewModel].
     */
    protected open val effect: SharedFlow<EFFECT> = _effect.asSharedFlow()

    private val emitter: Emitter<STATE, EFFECT> = object : Emitter<STATE, EFFECT> {
        override val state: StateEmitter<STATE> = { state: STATE ->
            Napier.d("RevolverViewModel ${this@RevolverViewModel::class.simpleName} emitting state ${state::class.simpleName}")
            _state.value = state
        }
        override val effect: EffectEmitter<EFFECT> = { effect: EFFECT ->
            viewModelScope.launch {
                Napier.d("RevolverViewModel ${this@RevolverViewModel::class.simpleName} emitting effect ${effect::class.simpleName}")
                _effect.emit(effect)
            }
        }
    }

    /** Routes an incoming [event] to its registered [EventHandler], or throws if none exists. */
    private suspend fun mapEvent(event: EVENT) {
        Napier.d("RevolverViewModel ${this@RevolverViewModel::class.simpleName} received event ${event::class.simpleName}")
        try {
            val handler = eventHandlers[event::class]
                ?: throw IllegalStateException("the event $event was fired without a handler to handle it")

            handler(event, emitter)
        } catch (e: Throwable) {
            Napier.w("Error caught in RevolverViewModel ${this::class.simpleName}", e)
            mapException(e)
        }
    }

    private suspend fun mapException(e: Throwable) {
        val errorHandler = errorHandlers.firstNotNullOfOrNull { (exceptionClass, errorHandler) ->
            errorHandler.takeIf { exceptionClass.isInstance(e) }
        }

        errorHandler?.invoke(e, emitter)
    }

    /**
     * Registers a [RevolverErrorHandler] instance for exception type [ERROR].
     * Delegates to [addErrorHandler] with the handler's [RevolverErrorHandler.handleError] function.
     *
     * @param ERROR the exception type this handler responds to.
     * @param errorHandler the reusable handler implementation.
     */
    inline fun <reified ERROR : Throwable> addErrorHandler(errorHandler: RevolverErrorHandler<STATE, EFFECT, ERROR>) {
        addErrorHandler(errorHandler::handleError)
    }

    /**
     * Registers a suspend lambda as an [ErrorHandler] for exception type [ERROR].
     *
     * Handlers are matched in registration order — register more specific types before broader ones.
     * Each exception type may have at most one handler.
     *
     * @param ERROR the exception type this handler responds to; must extend [Throwable].
     * @param handler the suspend function that receives the exception and an [Emitter].
     * @throws IllegalStateException if a handler for [ERROR] is already registered.
     */
    @Suppress("UNCHECKED_CAST")
    inline fun <reified ERROR : Throwable> addErrorHandler(noinline handler: ErrorHandler<ERROR, STATE, EFFECT>) {
        handler as? EventHandler<Throwable, STATE, EFFECT>
            ?: throw IllegalArgumentException("Error type ${ERROR::class::simpleName} must extend Throwable")

        internalErrorHandler(ERROR::class, handler)
    }

    /** @suppress Internal use only. */
    fun internalErrorHandler(type: KClass<*>, handler: EventHandler<Throwable, STATE, EFFECT>) {
        if (errorHandlers.containsKey(type)) {
            throw IllegalStateException("only one ErrorHandler can be registered for $type")
        }

        errorHandlers[type] = handler
    }

    /**
     * Registers a suspend lambda as an [EventHandler] for event type [T].
     *
     * Call this in the ViewModel's `init` block to wire up each event subtype to its handler.
     * Each event type may have at most one handler.
     *
     * ```kotlin
     * init {
     *     addEventHandler<ExampleEvent.Refresh>(::onRefresh)
     * }
     * ```
     *
     * @param T the [RevolverEvent] subtype this handler responds to.
     * @param handler the suspend function that receives the event and an [Emitter].
     * @throws IllegalStateException if a handler for [T] is already registered.
     */
    @Suppress("UNCHECKED_CAST")
    inline fun <reified T : EVENT> addEventHandler(noinline handler: EventHandler<T, STATE, EFFECT>) {
        handler as? EventHandler<EVENT, STATE, EFFECT>
            ?: throw IllegalArgumentException("RevolverEvent type ${T::class::simpleName} must extend EVENT")
        internalEventHandler(T::class, handler)
    }

    /** @suppress Internal use only. */
    fun internalEventHandler(type: KClass<*>, handler: EventHandler<EVENT, STATE, EFFECT>) {
        if (eventHandlers.containsKey(type)) {
            throw IllegalStateException("only one EventHandler can be registered for $type")
        }

        eventHandlers[type] = handler
    }

    /**
     * Sends an [event] to the ViewModel for processing. The corresponding [EventHandler] will be
     * invoked asynchronously on the ViewModel's coroutine scope.
     * Make it public in the ViewModel with its concrete event type, as shown on [RevolverViewModel].
     *
     * @throws IllegalStateException if the internal event channel cannot accept the event.
     */
    protected open fun emit(event: EVENT) {
        val delivered = events.trySend(event).isSuccess
        if (!delivered) {
            throw IllegalStateException("Missed event $event! You are doing something wrong during state transformation.")
        }
    }
}
