package com.umain.revolver

import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertSame

class TypedRevolverViewModel : RevolverViewModel<MyRevolverEvent, MyRevolverState, MyRevolverEffect>(
    initialState = MyRevolverState.InitialRevolverState,
) {
    val viewState: StateFlow<MyRevolverState> get() = stateFlow
    val viewEffect: SharedFlow<MyRevolverEffect> get() = effectFlow
    override fun emit(event: MyRevolverEvent) = super.emit(event)

    init {
        addEventHandler<MyRevolverEvent.FirstRevolverEvent> { _, emit -> emit.state(MyRevolverState.FirstRevolverState) }
        addEventHandler<MyRevolverEvent.TriggerEffectRevolverEvent> { _, emit -> emit.effect(MyRevolverEffect.FirstRevolverEffect) }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ViewStateTests {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun testTypedViewStateFollowsState() = runTest {
        // Given
        val viewModel = TypedRevolverViewModel()
        viewModel.viewState.test {
            // When
            viewModel.emit(MyRevolverEvent.FirstRevolverEvent)
            val initialState = awaitItem()
            val firstState = awaitItem()

            // Then
            assertIs<MyRevolverState.InitialRevolverState>(initialState)
            assertIs<MyRevolverState.FirstRevolverState>(firstState)
            assertSame(viewModel.state.value, viewModel.viewState.value)
        }
    }

    @Test
    fun testTypedViewEffectDeliversEffects() = runTest {
        // Given
        val viewModel = TypedRevolverViewModel()

        viewModel.viewEffect.test {
            // When
            viewModel.emit(MyRevolverEvent.TriggerEffectRevolverEvent)

            // Then
            assertIs<MyRevolverEffect.FirstRevolverEffect>(awaitItem())
        }
    }
}
