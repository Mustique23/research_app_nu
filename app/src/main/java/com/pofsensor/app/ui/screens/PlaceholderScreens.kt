package com.pofsensor.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Stub screens for routes that later modules will flesh out.
 * Kept here as one file to avoid code churn when they're replaced.
 */

// NOTE: CapturePlaceholderScreen removed in Module 3 — MakePhotoScreen is now
// wired directly into POFNavHost.

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsPlaceholderScreen(onBack: () -> Unit) =
    Placeholder("Sessions", "SessionSelectorScreen — implemented in a future module.", onBack)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalysisPlaceholderScreen(onBack: () -> Unit) =
    Placeholder("Analysis", "GraphsAndResultsScreen — implemented in Module 5.", onBack)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Placeholder(title: String, message: String, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
