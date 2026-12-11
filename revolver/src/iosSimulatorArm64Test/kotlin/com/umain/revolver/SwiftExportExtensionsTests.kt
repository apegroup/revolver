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
import com.umain.revolver.effect as generatedEffect
import com.umain.revolver.emit as generatedEmit
import com.umain.revolver.state as generatedState

@OptIn(ExperimentalCoroutinesApi::class)
class SwiftExportExtensionsTests {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun testGeneratedStateIsTypedAndFollowsState() = runTest {
        // Given
        val viewModel = MyRevolverViewModel()
        val typed: StateFlow<MyRevolverState> = viewModel.generatedState

        typed.test {
            // When
            viewModel.generatedEmit(MyRevolverEvent.FirstRevolverEvent)
            val initialState = awaitItem()
            val firstState = awaitItem()

            // Then
            assertIs<MyRevolverState.InitialRevolverState>(initialState)
            assertIs<MyRevolverState.FirstRevolverState>(firstState)
            assertSame(viewModel.state.value, typed.value)
        }
    }

    @Test
    fun testGeneratedEffectIsTypedAndDeliversEffects() = runTest {
        // Given
        val viewModel = MyRevolverViewModel()
        val typed: SharedFlow<MyRevolverEffect> = viewModel.generatedEffect

        typed.test {
            // When
            viewModel.emit(MyRevolverEvent.TriggerEffectRevolverEvent)

            // Then
            assertIs<MyRevolverEffect.FirstRevolverEffect>(awaitItem())
        }
    }
}
