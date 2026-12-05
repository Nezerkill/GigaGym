package ru.gigagym.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import ru.gigagym.app.AppContainer
import ru.gigagym.app.GigaGymApp

/** Единственный контейнер приложения; Activity и Compose берут зависимости отсюда. */
@Composable
fun rememberAppContainer(): AppContainer =
    (LocalContext.current.applicationContext as GigaGymApp).container

/**
 * Простая фабрика без DI-библиотеки: экраны создают ViewModel лениво,
 * а навигация сама владеет их жизненным циклом.
 */
fun appViewModelFactory(create: () -> ViewModel): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = create() as T
    }
