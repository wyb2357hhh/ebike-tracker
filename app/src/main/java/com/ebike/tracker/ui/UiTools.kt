package com.ebike.tracker.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.ebike.tracker.EbikeApp
import com.ebike.tracker.data.RideRepository

@Composable
fun rememberRepository(): RideRepository {
    val context = LocalContext.current
    return remember(context) { (context.applicationContext as EbikeApp).repository }
}

inline fun <reified T : ViewModel> simpleViewModelFactory(
    crossinline create: () -> T
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = create() as VM
}
