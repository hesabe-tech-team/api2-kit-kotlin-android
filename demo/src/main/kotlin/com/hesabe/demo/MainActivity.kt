package com.hesabe.demo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.hesabe.sdk.ui.HesabeCheckoutSheet

class MainActivity : ComponentActivity() {
    private val model: CheckoutModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    HesabeDemo(model)
                }
            }
        }
    }
}

/** The demo's three screens, and the checkout sheet they all pay through. */
@Composable
private fun HesabeDemo(model: CheckoutModel) {
    // The whole integration: the sheet as an Activity Result contract. The result arrives
    // here once Hesabe has been asked how the payment ended, also when Android closed the
    // app behind the sheet in the meantime.
    val checkout = rememberLauncherForActivityResult(HesabeCheckoutSheet.Contract()) { result ->
        model.finish(result)
    }
    val request = model.sheetRequest
    LaunchedEffect(request) {
        if (request != null) {
            checkout.launch(request)
            model.sheetPresented()
        }
    }

    BackHandler(enabled = model.path.isNotEmpty()) { model.path = model.path.dropLast(1) }

    when (val route = model.path.lastOrNull()) {
        null -> CheckoutScreen(model)
        Route.History -> HistoryScreen(
            records = model.history.records,
            onOpen = { model.path = model.path + Route.Result(it.id) },
            onClear = model.history::clear,
            onBack = { model.path = model.path.dropLast(1) },
        )
        is Route.Result -> {
            val record = model.history[route.id]
            if (record == null) {
                // The history was cleared under the screen.
                LaunchedEffect(route) { model.path = model.path.dropLast(1) }
            } else {
                ResultScreen(
                    record = record,
                    isChecking = route.id in model.checking,
                    onRetry = model.retry(record),
                    onCheckAgain = if (record.token == null) null else ({ model.checkAgain(route.id) }),
                    onDone = { model.path = model.path.dropLast(1) },
                )
            }
        }
    }
}
