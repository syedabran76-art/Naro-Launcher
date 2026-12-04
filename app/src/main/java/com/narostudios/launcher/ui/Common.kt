package com.narostudios.launcher.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.narostudios.launcher.AppContainer

@Composable
inline fun <reified T : ViewModel> naroViewModel(container: AppContainer, crossinline make: (AppContainer) -> T): T =
    viewModel(modelClass = T::class.java, factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <V : ViewModel> create(modelClass: Class<V>): V = make(container) as V
    })

/** Turns any throwable into text a person can act on. */
fun Throwable.userMessage(): String = message?.takeIf { it.isNotBlank() } ?: (javaClass.simpleName + " (no details)")
