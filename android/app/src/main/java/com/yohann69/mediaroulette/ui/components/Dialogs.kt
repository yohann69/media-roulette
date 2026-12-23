package com.yohann69.mediaroulette.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yohann69.mediaroulette.R

@Composable
fun InfoDialog(
    icon: ImageVector,
    title: String,
    message: String,
    onDismiss: () -> Unit,
    confirm: String = stringResource(R.string.common_close),
    onConfirm: () -> Unit = onDismiss,
    /** A second way out. None by default. */
    cancel: String? = null,
    onCancel: () -> Unit = onDismiss,
) = AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary) },
    title = { Text(title, style = MaterialTheme.typography.headlineSmallEmphasized) },
    text = { Text(message, style = MaterialTheme.typography.bodyLarge) },
    confirmButton = { Button(tap(onConfirm), shapes = ButtonDefaults.shapes()) { Text(confirm) } },
    dismissButton = cancel?.let { { TextButton(tap(onCancel), shapes = ButtonDefaults.shapes()) { Text(it) } } },
)
