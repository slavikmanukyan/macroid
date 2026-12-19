package dev.macroid.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairingScreen(onBack: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text("Pair") }) }) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Scan the QR code shown in the Mac menu bar, or enter the 6-digit code and MagicDNS name (for example my-mac.tailnet.ts.net). Android cleartext ws:// requires MagicDNS; CGNAT literals are not permitted by network security config.")
            Button(onClick = onBack) { Text("Back") }
        }
    }
}
