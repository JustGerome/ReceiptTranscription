package com.receipttranscription

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.NumberFormat
import java.util.Locale

private val Navy = Color(0xFF1F4E78)
private val DupRed = Color(0xFFFFE3E3)
private val WarnRed = Color(0xFFC62828)
private val WarnAmber = Color(0xFFB26A00)

// list column widths: Date, SI, Amount
private const val DateW = 1.1f
private const val SiW = 1.3f
private const val AmountW = 1f

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Navy)) {
                App()
            }
        }
    }
}

private fun peso(a: Double): String =
    "₱" + NumberFormat.getNumberInstance(Locale.US).apply {
        minimumFractionDigits = 2; maximumFractionDigits = 2
    }.format(a)

@Composable
fun App(vm: MainViewModel = viewModel()) {
    val draft = vm.queue.firstOrNull()
    if (draft != null) {
        ApprovalScreen(vm, draft)
    } else {
        PeriodScreen(vm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodScreen(vm: MainViewModel) {
    val context = LocalContext.current
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var periodMenuOpen by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = cameraUri
        if (ok && uri != null) vm.readPhotos(listOf(Uri.parse(uri)))
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        vm.readPhotos(uris)
    }
    val periodReceipts = vm.periodReceipts

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Box {
                        Row(
                            Modifier.clickable { periodMenuOpen = true }.testTag("period"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text("Period", style = MaterialTheme.typography.labelSmall, color = Color(0xFFBBD3EA))
                                Text(Periods.label(vm.period))
                            }
                            Icon(Icons.Default.ArrowDropDown, contentDescription = "Choose period")
                        }
                        DropdownMenu(expanded = periodMenuOpen, onDismissRequest = { periodMenuOpen = false }) {
                            vm.periods().forEach { p ->
                                val n = vm.receipts.count { it.period == p }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            Periods.label(p) + if (n > 0) "  ($n)" else "",
                                            fontWeight = if (p == vm.period) FontWeight.Bold else FontWeight.Normal,
                                        )
                                    },
                                    onClick = { vm.selectPeriod(p); periodMenuOpen = false },
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Navy, titleContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                actions = {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("menu")) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Export period to Excel (.xlsx)") }, onClick = {
                            menuOpen = false; share(context, periodReceipts, vm.period, excel = true)
                        })
                        DropdownMenuItem(text = { Text("Export period to CSV") }, onClick = {
                            menuOpen = false; share(context, periodReceipts, vm.period, excel = false)
                        })
                        DropdownMenuItem(text = { Text("Add manually") }, onClick = {
                            menuOpen = false; vm.newManual()
                        })
                        DropdownMenuItem(text = { Text("Delete this period's receipts") }, onClick = {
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
                    modifier = Modifier.weight(1f).height(52.dp).testTag("scan"),
                ) { Text("Snap photo") }
                OutlinedButton(
                    onClick = {
                        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.weight(1f).height(52.dp).testTag("upload"),
                ) { Text("Upload") }
            }
        },
    ) { padding ->
        val dups = vm.duplicateSis()
        Column(Modifier.padding(padding).fillMaxSize()) {
            SummaryCard(vm.period, count = periodReceipts.size, total = vm.periodTotal,
                duplicates = periodReceipts.map { it.si }.filter { it in dups }.distinct().size)
            vm.progress?.let { (done, total) ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text("Reading photo ${minOf(done + 1, total)} of $total…", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(
                        progress = { done.toFloat() / total },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
            if (periodReceipts.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "No receipts in ${Periods.label(vm.period)} yet.\n\n" +
                            "Snap a photo or upload receipts. Date, SI and Amount are read for you to approve.",
                        textAlign = TextAlign.Center,
                        color = Color.Gray,
                    )
                }
            } else {
                HeaderRow()
                LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(Exporter.sorted(periodReceipts), key = { it.id }) { r ->
                        ReceiptRow(r, isDuplicate = r.si in dups) { vm.edit(r) }
                        HorizontalDivider(color = Color(0xFFEAEAEA))
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Delete ${Periods.label(vm.period)}?") },
            text = {
                Text("This removes the ${periodReceipts.size} receipts of this period from the app. " +
                    "Export them first if you need them.")
            },
            confirmButton = {
                TextButton(onClick = { vm.deletePeriod(vm.period); confirmClear = false }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SummaryCard(period: String, count: Int, total: Double, duplicates: Int) {
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFEFF4FA)),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${Periods.label(period)} total", style = MaterialTheme.typography.labelLarge, color = Color.Gray)
                Text(peso(total), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("total"))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(if (count == 1) "1 receipt" else "$count receipts", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("count"))
                if (duplicates > 0) {
                    Text(if (duplicates == 1) "1 SI saved twice" else "$duplicates SIs saved twice", color = WarnRed, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun HeaderRow() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("Date", Modifier.weight(DateW), fontWeight = FontWeight.Bold)
        Text("SI", Modifier.weight(SiW), fontWeight = FontWeight.Bold)
        Text("Amount", Modifier.weight(AmountW), fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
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
        val style = MaterialTheme.typography.bodyMedium
        Text(r.date, Modifier.weight(DateW), style = style, maxLines = 1, softWrap = false)
        Text(r.si, Modifier.weight(SiW), style = style, maxLines = 1, softWrap = false)
        Text(peso(r.amount), Modifier.weight(AmountW), style = style, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
    }
}

/** One screen to approve what was read: the photo on top, the parsed fields below. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ApprovalScreen(vm: MainViewModel, draft: Draft) {
    // Re-key the fields on each new draft so they start from what was read
    var date by remember(draft) { mutableStateOf(draft.date) }
    var si by remember(draft) { mutableStateOf(draft.si) }
    var amount by remember(draft) { mutableStateOf(draft.amount) }
    var store by remember(draft) { mutableStateOf(draft.establishment) }
    var tin by remember(draft) { mutableStateOf(draft.tin) }
    val target = draft.period
    var error by remember(draft) { mutableStateOf<String?>(null) }
    val editing = draft.editingId != null
    val dupes = vm.existingWithSi(si, draft.editingId)
    val queued = vm.queue.size

    BackHandler { vm.skipDraft() }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (editing) "Edit receipt" else "Approve receipt")
                        Text(
                            (if (editing) "In ${Periods.label(target)}" else "Adding to ${Periods.label(target)}") + if (queued > 1) "  ·  ${queued - 1} more after this" else "",
                            style = MaterialTheme.typography.labelMedium, color = Color(0xFFBBD3EA),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Navy, titleContentColor = Color.White),
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().background(Color.White).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(onClick = { vm.skipDraft() }, modifier = Modifier.weight(1f).height(52.dp).testTag("skip")) {
                    Text(if (editing) "Cancel" else "Skip")
                }
                Button(
                    onClick = { error = vm.saveDraft(draft.copy(date = date, si = si, amount = amount, period = target, establishment = store, tin = tin)) },
                    modifier = Modifier.weight(1f).height(52.dp).testTag("save"),
                ) { Text(if (editing) "Save" else "Approve") }
            }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            draft.photo?.let { PhotoPreview(it) }
            draft.note?.let { Text(it, color = WarnAmber) }
            OutlinedTextField(date, { date = it }, label = { Text("Date (MM/DD/YYYY)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("date"))
            OutlinedTextField(si, { si = it.filter(Char::isDigit) }, label = { Text("SI number") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().testTag("si"))
            if (dupes.isNotEmpty()) {
                val d = dupes.first()
                Text(
                    "SI ${si.trim()} is already saved in ${Periods.label(d.period)} (${d.date}, ${peso(d.amount)}). " +
                        "Skip it if this is the same receipt.",
                    color = WarnRed,
                )
            }
            OutlinedTextField(amount, { amount = it }, label = { Text("Amount (₱)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().testTag("amount"))
            OutlinedTextField(store, { store = it }, label = { Text("Establishment") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("establishment"))
            OutlinedTextField(tin, { v ->
                    tin = v.filter { it.isDigit() || it == '-' }
                    // a TIN you have used before brings back its store name
                    vm.storeBook()[tin]?.let { store = it }
                }, label = { Text("TIN of establishment") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().testTag("tin"))

            error?.let { Text(it, color = WarnRed) }
            if (editing) {
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = { vm.delete(draft.editingId!!) }) {
                    Text("Delete this receipt", color = WarnRed)
                }
            }
        }
    }
}

@Composable
private fun PhotoPreview(uri: String) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var zoomed by remember { mutableStateOf(false) }
    LaunchedEffect(uri) { bitmap = withContext(Dispatchers.IO) { loadPreview(context, Uri.parse(uri)) } }
    bitmap?.let {
        Image(
            it.asImageBitmap(),
            contentDescription = "Receipt photo",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().height(200.dp).background(Color(0xFFF2F2F2))
                .clickable { zoomed = true }.testTag("photo"),
        )
        Text("Tap the photo to enlarge", style = MaterialTheme.typography.labelSmall, color = Color.Gray,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        if (zoomed) PhotoZoom(it) { zoomed = false }
    }
}

/** Full-screen photo: pinch to zoom, drag to move, tap to close. */
@Composable
private fun PhotoZoom(bitmap: Bitmap, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                }
                .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) }
                .testTag("photoZoom"),
        ) {
            Image(
                bitmap.asImageBitmap(), contentDescription = "Receipt photo, enlarged",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer(
                    scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y,
                ),
            )
        }
    }
}

private fun loadPreview(context: Context, uri: Uri): Bitmap? = runCatching {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1200) sample *= 2
    val bmp = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    val degrees = resolver.openInputStream(uri)?.use {
        when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } ?: 0f
    if (degrees == 0f) bmp
    else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)
}.getOrNull()

private fun newCameraUri(context: Context): Uri {
    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
    val file = File(dir, "receipt_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}

private fun share(context: Context, receipts: List<Receipt>, period: String, excel: Boolean) {
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    val file = File(dir, "Receipts_$period." + if (excel) "xlsx" else "csv")
    if (excel) file.outputStream().use { Exporter.xlsx(receipts, it, Periods.label(period)) }
    else file.writeText(Exporter.csv(receipts))
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = if (excel) "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" else "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "Receipts – ${Periods.label(period)}")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Export ${Periods.label(period)}"))
}
