/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.aryan.reader.shared.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aryan.reader.shared.opds.OpdsCatalog

/** Host part of a catalog address. */
internal fun sharedOpdsHost(url: String): String =
    url.substringAfter("://").substringBefore('/').substringAfter('@').removePrefix("www.").ifBlank { url }

/**
 * Top of the catalog area: the whole form right here. Only the address is required; name,
 * user name and password are optional.
 */
@Composable
internal fun SharedOpdsAddressCard(
    onAdd: (name: String, url: String, username: String?, password: String?) -> Unit,
) {
    var url by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    // Not saveable on purpose: a password does not belong in the saved instance state.
    var password by remember { mutableStateOf("") }
    var hintShown by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val optional = readerString("opds_optional", "optional")

    fun add() {
        if (url.isBlank()) return
        onAdd(
            name.trim().ifBlank { sharedOpdsHost(url.trim()) },
            url.trim(),
            username.trim().ifBlank { null },
            password.ifBlank { null },
        )
        url = ""
        name = ""
        username = ""
        password = ""
    }

    SharedHeroCard {
        Box(Modifier.fillMaxWidth()) {
            SharedFloatingOrb(Icons.Default.Explore, Modifier.align(Alignment.Center))
            IconButton(onClick = { hintShown = !hintShown }, modifier = Modifier.align(Alignment.TopEnd)) {
                Icon(Icons.Default.Info, contentDescription = readerString("opds_hint_toggle", "Show help"))
            }
        }
        AnimatedVisibility(visible = hintShown) {
            Text(
                readerString(
                    "opds_hint",
                    "A catalog (OPDS) is an online library. Enter its address to browse and download books.",
                ),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(readerString("opds_address_hint", "Catalog address")) },
            placeholder = { Text("https://example.com/opds") },
            leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            trailingIcon = {
                if (url.isEmpty()) {
                    IconButton(onClick = { clipboard.getText()?.text?.trim()?.let { url = it } }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = readerString("opds_paste", "Paste"))
                    }
                } else {
                    IconButton(onClick = { url = "" }) {
                        Icon(Icons.Default.Close, contentDescription = readerString("action_close", "Close"))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("${readerString("catalog_name", "Catalog name")} ($optional)") },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("${readerString("username", "Username")} ($optional)") },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("${readerString("password", "Password")} ($optional)") },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { add() }, enabled = url.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(readerString("opds_quick_add", "Save catalog"), maxLines = 1)
        }
    }
}

/** One saved catalog, laid out like a saved site. */
@Composable
internal fun SharedOpdsCatalogRow(
    catalog: OpdsCatalog,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    SharedPressCard(onClick = onOpen) {
        Row(
            Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SharedSiteTile(catalog.title)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(catalog.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sharedOpdsHost(catalog.url), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (catalog.isDefault) {
                    Text(
                        readerString("preset_label", "Preset"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = readerString("opds_more", "More"))
                }
                SharedDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(readerString("opds_copy_link", "Copy link")) },
                        leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                        onClick = { menu = false; clipboard.setText(AnnotatedString(catalog.url)) },
                    )
                    if (!catalog.isDefault) {
                        DropdownMenuItem(
                            text = { Text(readerString("label_edit", "Edit")) },
                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                            onClick = { menu = false; onEdit() },
                        )
                        DropdownMenuItem(
                            text = { Text(readerString("action_remove", "Remove")) },
                            leadingIcon = { Icon(Icons.Default.Delete, null) },
                            onClick = { menu = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}
