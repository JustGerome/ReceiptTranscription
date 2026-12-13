package com.receipttranscription

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File
import java.text.NumberFormat
import java.util.Locale

private val Navy = Color(0xFF1F4E78)
private val DupRed = Color(0xFFFFE3E3)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Navy)) {
                ReceiptsScreen()
            }
        }
    }
}

private fun peso(a: Double): String =
    "₱" + NumberFormat.getNumberInstance(Locale.US).apply {
        minimumFractionDigits = 2; maximumFractionDigits = 2
    }.format(a)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptsScreen(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = cameraUri
        if (ok && uri != null) vm.readPhotos(listOf(Uri.parse(uri)))
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        vm.readPhotos(uris)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Receipts") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Navy, titleContentColor = Color.White, actionIconContentColor = Color.White,
                ),
                actions = {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("menu")) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Export to Excel (.xlsx)") }, onClick = {
                            menuOpen = false; share(context, vm.receipts, excel = true)
                        })
                        DropdownMenuItem(text = { Text("Export to CSV") }, onClick = {
                            menuOpen = false; share(context, vm.receipts, excel = false)
                        })
                        DropdownMenuItem(text = { Text("Add manually") }, onClick = {
                            menuOpen = false; vm.newManual()
                        })
                        DropdownMenuItem(text = { Text("Delete all receipts") }, onClick = {
                            menuOpen = false; confirmClear = true
                        })
                    }
                },
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().background(Color.White).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = {
                        val uri = newCameraUri(context)
                        cameraUri = uri.toString()
                        camera.launch(uri)
                    },
                    modifier = Modifier.weight(1f).height(52.dp),
                ) { Text("Scan receipt") }
                OutlinedButton(
                    onClick = {
                        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.weight(1f).height(52.dp),
                ) { Text("From gallery") }
            }
        },
    ) { padding ->
        val dups = vm.duplicateSis()
        Column(Modifier.padding(padding).fillMaxSize()) {
            SummaryCard(count = vm.receipts.size, total = vm.total, duplicates = dups.size)
            vm.progress?.let { (done, total) ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text("Reading photo ${minOf(done + 1, total)} of $total…", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(
                        progress = { done.toFloat() / total },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
            if (vm.receipts.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "No receipts yet.\nScan a receipt or pick photos from your gallery. " +
                            "Date, SI and Amount are read automatically for you to check.",
                        textAlign = TextAlign.Center,
                        color = Color.Gray,
                    )
                }
            } else {
                HeaderRow()
                LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(Exporter.sorted(vm.receipts), key = { it.id }) { r ->
                        ReceiptRow(r, isDuplicate = r.si in dups) { vm.edit(r) }
                        HorizontalDivider(color = Color(0xFFEAEAEA))
                    }
                }
            }
        }
    }

    vm.queue.firstOrNull()?.let { draft ->
        ReviewDialog(
            draft = draft,
            queued = vm.queue.size,
            existing = { si -> vm.existingWithSi(si, draft.editingId) },
            onSave = vm::saveDraft,
            onSkip = vm::skipDraft,
            onDelete = { id -> vm.delete(id) },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Delete all receipts?") },
            text = { Text("This removes all ${vm.receipts.size} saved receipts from the app. Export them first if you need them.") },
            confirmButton = { TextButton(onClick = { vm.deleteAll(); confirmClear = false }) { Text("Delete all") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SummaryCard(count: Int, total: Double, duplicates: Int) {
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFEFF4FA)),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Total", style = MaterialTheme.typography.labelLarge, color = Color.Gray)
                Text(peso(total), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("total"))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("$count receipts", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("count"))
                if (duplicates > 0) {
                    Text("$duplicates duplicate SI", color = Color(0xFFC62828), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun HeaderRow() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("Date", Modifier.weight(1f), fontWeight = FontWeight.Bold)
        Text("SI", Modifier.weight(1.2f), fontWeight = FontWeight.Bold)
        Text("Amount", Modifier.weight(1f), fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
    }
    HorizontalDivider()
}

@Composable
private fun ReceiptRow(r: Receipt, isDuplicate: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (isDuplicate) DupRed else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(r.date, Modifier.weight(1f))
        Text(r.si, Modifier.weight(1.2f))
        Text(peso(r.amount), Modifier.weight(1f), textAlign = TextAlign.End)
    }
}

@Composable
private fun ReviewDialog(
    draft: Draft,
    queued: Int,
    existing: (String) -> List<Receipt>,
    onSave: (Draft) -> String?,
    onSkip: () -> Unit,
    onDelete: (Long) -> Unit,
) {
    // Re-key the fields on each new draft so they start from what was read
    var date by remember(draft) { mutableStateOf(draft.date) }
    var si by remember(draft) { mutableStateOf(draft.si) }
    var amount by remember(draft) { mutableStateOf(draft.amount) }
    var error by remember(draft) { mutableStateOf<String?>(null) }
    val editing = draft.editingId != null
    val dupes = existing(si)

    AlertDialog(
        onDismissRequest = {},
        title = {
            Text(if (editing) "Edit receipt" else if (queued > 1) "Check receipt ($queued left)" else "Check receipt")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                draft.note?.let { Text(it, color = Color(0xFFB26A00)) }
                OutlinedTextField(date, { date = it }, label = { Text("Date (MM/DD/YYYY)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("date"))
                OutlinedTextField(si, { si = it.filter(Char::isDigit) }, label = { Text("SI number") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("si"))
                OutlinedTextField(amount, { amount = it }, label = { Text("Amount (₱)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("amount"))
                if (dupes.isNotEmpty()) {
                    Text(
                        "SI ${si.trim()} is already saved (${dupes.first().date}, ${peso(dupes.first().amount)}). " +
                            "Skip it if this is the same receipt.",
                        color = Color(0xFFC62828),
                    )
                }
                error?.let { Text(it, color = Color(0xFFC62828)) }
                if (editing) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = { onDelete(draft.editingId!!) }) {
                        Text("Delete this receipt", color = Color(0xFFC62828))
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { error = onSave(draft.copy(date = date, si = si, amount = amount)) },
                modifier = Modifier.testTag("save")) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onSkip, modifier = Modifier.testTag("skip")) { Text(if (editing) "Cancel" else "Skip") }
        },
    )
}

private fun newCameraUri(context: Context): Uri {
    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
    val file = File(dir, "receipt_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}

private fun share(context: Context, receipts: List<Receipt>, excel: Boolean) {
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    val file = File(dir, if (excel) "Receipts.xlsx" else "Receipts.csv")
    if (excel) file.outputStream().use { Exporter.xlsx(receipts, it) } else file.writeText(Exporter.csv(receipts))
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = if (excel) "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" else "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Export receipts"))
}
