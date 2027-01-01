package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * First-run explanation for broad storage access. All-files access is
 * recommended for a full file manager, but it is no longer mandatory:
 * [onExit] continues in limited mode (private workspace + SAF grants).
 */
@Composable
fun StoragePermissionGate(
    onAllow: () -> Unit,
    onExit: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Storage access required",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("startup_storage_title")
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Allow access to manage all files to browse /storage/emulated/0/. " +
                "After access is granted, NovaPane opens that folder. " +
                "You can also continue without it and use NovaPane's private workspace plus folders you grant through the system picker — access can be granted later from the drawer.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("startup_storage_explanation")
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onAllow,
            modifier = Modifier.testTag("startup_allow_storage")
        ) {
            Text("Allow storage access")
        }
        TextButton(
            onClick = onExit,
            modifier = Modifier.testTag("startup_exit")
        ) {
            Text("Continue without access")
        }
    }
}

/** Lightweight first-frame UI while optional workspace data is prepared on IO. */
@Composable
fun StartupLoadingScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(modifier = Modifier.testTag("startup_loading"))
    }
}
