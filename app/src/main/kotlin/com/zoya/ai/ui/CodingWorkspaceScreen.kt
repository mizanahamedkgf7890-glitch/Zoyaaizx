package com.zoya.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zoya.ai.model.CodingLanguageOption
import com.zoya.ai.model.CodingWorkspaceState
import com.zoya.ai.ui.theme.CobaltBlue
import com.zoya.ai.ui.theme.CyanRim
import com.zoya.ai.ui.theme.ElectricPurple
import com.zoya.ai.ui.theme.HairlineStroke
import com.zoya.ai.ui.theme.ObsidianBg
import com.zoya.ai.ui.theme.SurfaceElevated
import com.zoya.ai.ui.theme.TextPrimary
import com.zoya.ai.ui.theme.TextSecondary

@Composable
fun CodingWorkspaceScreen(
    state: CodingWorkspaceState,
    onBackClick: () -> Unit,
    onSelectLanguage: (CodingLanguageOption) -> Unit,
    onPromptChanged: (String) -> Unit,
    onErrorChanged: (String) -> Unit,
    onEditorChanged: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onCreateFile: (String) -> Unit,
    onSaveEditor: () -> Unit,
    onDeleteFile: (String) -> Unit,
    onGenerateClick: () -> Unit,
    onDebugClick: () -> Unit,
    onOfflineScaffoldClick: () -> Unit,
    onConfirmOverwrite: () -> Unit,
    onCancelOverwrite: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var previewMode by remember { mutableStateOf(false) }
    var newFileDialogOpen by remember { mutableStateOf(false) }
    var newFilePathInput by remember { mutableStateOf("src/Helper.kt") }
    var copiedNotice by remember { mutableStateOf(false) }

    if (state.pendingOverwritePaths.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onCancelOverwrite,
            containerColor = SurfaceElevated,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Confirm File Overwrite", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Text(
                    text = "These files already exist inside zoya_workspace:\n\n" +
                        state.pendingOverwritePaths.joinToString("\n") { "• $it" } +
                        "\n\nOverwrite them with the new generated code?",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmOverwrite,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                ) { Text("Overwrite") }
            },
            dismissButton = {
                TextButton(onClick = onCancelOverwrite) { Text("Keep Existing", color = TextSecondary) }
            }
        )
    }

    if (newFileDialogOpen) {
        AlertDialog(
            onDismissRequest = { newFileDialogOpen = false },
            containerColor = SurfaceElevated,
            title = { Text("Create Workspace File", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = newFilePathInput,
                    onValueChange = { newFilePathInput = it },
                    label = { Text("Relative path (e.g. src/Utils.kt)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanRim,
                        unfocusedBorderColor = HairlineStroke,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newFilePathInput.isNotBlank()) {
                            onCreateFile(newFilePathInput.trim())
                            newFileDialogOpen = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { newFileDialogOpen = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onBackClick) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Column {
                    Text("ZOYA Coding Assistant", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("Sandboxed app-private zoya_workspace · Shell execution disabled", color = TextSecondary, fontSize = 10.sp)
                }
            }
            IconButton(onClick = {
                newFilePathInput = state.selectedLanguage.defaultFilePath
                newFileDialogOpen = true
            }) {
                Icon(Icons.Rounded.Add, contentDescription = "New workspace file", tint = CyanRim)
            }
        }

        // Stack / Language Tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CodingLanguageOption.entries.forEach { option ->
                val selected = state.selectedLanguage == option
                Surface(
                    onClick = { onSelectLanguage(option) },
                    color = if (selected) ElectricPurple.copy(alpha = 0.4f) else SurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (selected) CyanRim else HairlineStroke)
                ) {
                    Text(
                        text = option.label,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Prompt & Error Inputs
        Surface(
            color = SurfaceElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineStroke)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.promptInput,
                    onValueChange = onPromptChanged,
                    label = { Text("Describe code, app screen, or workflow to generate", fontSize = 12.sp) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanRim,
                        unfocusedBorderColor = HairlineStroke,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                OutlinedTextField(
                    value = state.errorInput,
                    onValueChange = onErrorChanged,
                    label = { Text("Optional: Paste compiler error or stack trace to debug", fontSize = 12.sp) },
                    minLines = 1,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricPurple,
                        unfocusedBorderColor = HairlineStroke,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onGenerateClick,
                        enabled = !state.isGenerating,
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        if (state.isGenerating) {
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(5.dp))
                        Text("Generate", fontSize = 12.sp)
                    }

                    OutlinedButton(
                        onClick = onDebugClick,
                        enabled = !state.isGenerating,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.BugReport, contentDescription = null, tint = CyanRim, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Debug", fontSize = 12.sp, color = TextPrimary)
                    }

                    OutlinedButton(
                        onClick = onOfflineScaffoldClick,
                        enabled = !state.isGenerating,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Code, contentDescription = null, tint = CobaltBlue, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Starter", fontSize = 12.sp, color = TextPrimary)
                    }
                }

                Text(
                    text = state.statusMessage,
                    color = CyanRim,
                    fontSize = 11.sp
                )
            }
        }

        // Workspace Files Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            state.files.forEach { fileEntry ->
                val active = fileEntry.relativePath == state.activeFilePath
                Surface(
                    onClick = { onOpenFile(fileEntry.relativePath) },
                    color = if (active) CobaltBlue.copy(alpha = 0.28f) else SurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (active) CyanRim else HairlineStroke)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = fileEntry.relativePath,
                            color = TextPrimary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(
                            onClick = { onDeleteFile(fileEntry.relativePath) },
                            modifier = Modifier.size(18.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete file", tint = TextSecondary, modifier = Modifier.size(13.dp))
                        }
                    }
                }
            }
        }

        // Code Editor & Preview Card
        Surface(
            color = SurfaceElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineStroke)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.activeFilePath.ifBlank { "No file selected" },
                        color = CyanRim,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = { previewMode = !previewMode }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = if (previewMode) Icons.Rounded.Code else Icons.Rounded.Visibility,
                                contentDescription = "Toggle edit or preview",
                                tint = TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(onClick = {
                            clipboard.setText(AnnotatedString(state.editorContent))
                            copiedNotice = true
                        }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy code", tint = CyanRim, modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = onSaveEditor, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Save, contentDescription = "Save file", tint = Color(0xFF34D399), modifier = Modifier.size(16.dp))
                        }
                    }
                }

                if (copiedNotice) {
                    Text("Code copied to clipboard.", color = Color(0xFF34D399), fontSize = 11.sp)
                }

                if (previewMode) {
                    val numberedCode = remember(state.editorContent) {
                        state.editorContent.lines().mapIndexed { idx, line ->
                            "${(idx + 1).toString().padStart(3, ' ')} | $line"
                        }.joinToString("\n")
                    }
                    Surface(
                        color = Color(0xFF090B12),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineStroke),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp, max = 320.dp)
                    ) {
                        Text(
                            text = numberedCode.ifBlank { "   | (empty file)" },
                            color = TextPrimary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .padding(10.dp)
                                .verticalScroll(rememberScrollState())
                                .horizontalScroll(rememberScrollState())
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = state.editorContent,
                        onValueChange = onEditorChanged,
                        minLines = 8,
                        maxLines = 16,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = TextPrimary
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanRim,
                            unfocusedBorderColor = HairlineStroke,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                }
            }
        }

        if (state.explanationText.isNotBlank()) {
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineStroke)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Zoya Notes & Explanation", color = CyanRim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(state.explanationText, color = TextPrimary, fontSize = 12.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}
