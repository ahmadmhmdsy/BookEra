package app.bookera.ui.screens.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.bookera.R
import app.bookera.ui.theme.LocalAppThemeTokens

@Composable
internal fun ReaderPasswordCard(
    wrongPassword: Boolean,
    onSubmit: (String) -> Unit,
    onBackToLibrary: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    // Plain remember on purpose: saved instance state could write the password to disk.
    var password by remember { mutableStateOf("") }
    // Empty the field with each attempt. A small file is checked so fast that this card may never leave
    // the screen, and the next attempt would then be typed after the wrong password.
    val submit = {
        val entered = password
        if (entered.isNotEmpty()) {
            password = ""
            onSubmit(entered)
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = tokens.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .testTag("reader_password_card")
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                tint = tokens.primary,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = stringResource(R.string.reader_password_title),
                style = MaterialTheme.typography.headlineSmall,
                color = tokens.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.reader_password_body),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(stringResource(R.string.reader_password_label)) },
                isError = wrongPassword && password.isEmpty(),
                supportingText = if (wrongPassword) {
                    {
                        Text(
                            text = stringResource(R.string.reader_password_wrong),
                            modifier = Modifier.testTag("reader_password_wrong")
                        )
                    }
                } else {
                    null
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reader_password_input")
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onBackToLibrary,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_password_back_button")
                ) {
                    Text(stringResource(R.string.reader_back_to_library))
                }
                Button(
                    onClick = submit,
                    enabled = password.isNotEmpty(),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_password_submit")
                ) {
                    Text(stringResource(R.string.reader_password_open))
                }
            }
        }
    }
}
