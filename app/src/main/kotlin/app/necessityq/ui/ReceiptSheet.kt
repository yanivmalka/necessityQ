package app.necessityq.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.necessityq.domain.Quantity
import app.necessityq.domain.ReceiptItem
import app.necessityq.domain.ReceiptLinks
import app.necessityq.platform.ImageCodec
import app.necessityq.ui.icons.Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "קריאת קבלה" (in the history): the link of the digital receipt that arrives by SMS (pasted here, or opened or shared
 * to the app), or a photo or screenshot of a receipt, is read by the model into its products, which are recorded as
 * purchases once the household confirms. Hidden in single-device mode (the reading is done in the cloud).
 */
@Composable
fun ReceiptCard(vm: AppViewModel) {
    if (!vm.receiptsAvailable) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val busy by vm.receipt.collectAsStateWithLifecycle()

    fun read(uri: android.net.Uri) {
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) { ImageCodec.fromUri(context, uri, ImageCodec.RECEIPT_SIDE) }
            if (bitmap == null) vm.reportError("לא ניתן לקרוא את התמונה") else vm.readReceipt(bitmap)
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) read(uri) }
    // the receipt's own PDF ("להורדת מסמך המקור" on the receipt page): all its items, not only the first ten
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.readReceiptUri(uri, "application/pdf") }
    // the camera writes the full-size photo into a file of ours; kept across the activity being recreated
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val path = cameraPath
        cameraPath = null
        if (taken && path != null) {
            val file = java.io.File(path)
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    ImageCodec.fromUri(context, android.net.Uri.fromFile(file), ImageCodec.RECEIPT_SIDE).also { file.delete() }
                }
                if (bitmap == null) vm.reportError("לא ניתן לקרוא את התמונה") else vm.readReceipt(bitmap)
            }
        }
    }
    fun openCamera() {
        runCatching {
            val (file, uri) = ImageCodec.newCameraFile(context)
            cameraPath = file.absolutePath
            camera.launch(uri)
        }.onFailure { cameraPath = null; vm.reportError("לא ניתן לפתוח את המצלמה") }
    }

    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("קריאת קבלה", fontWeight = FontWeight.SemiBold)
            Text(
                "הדביקו את הקישור לקבלה הדיגיטלית מה-SMS, או בחרו את קובץ ה-PDF שלה (\"להורדת מסמך המקור\" בדף הקבלה): בקובץ יש את כל הפריטים. אפשר גם לצלם קבלה. המוצרים נרשמים בהיסטוריה, והרשימה לומדת מהם.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            var link by rememberSaveable { mutableStateOf("") }
            fun readLink() {
                val found = ReceiptLinks.find(link)
                if (found == null) vm.reportError("לא נמצא קישור לקבלה. נתמכים כרגע קישורים של רמי לוי (digi.rami-levy.co.il).")
                else { link = ""; vm.readReceiptLink(found) }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = link, onValueChange = { link = it },
                    label = { Text("קישור לקבלה") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = ::readLink, enabled = busy == null && link.isNotBlank()) { Text("קריאה") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pdf.launch("application/pdf") }, enabled = busy == null, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.AttachFile, null)
                    Text("  קובץ PDF")
                }
                OutlinedButton(onClick = ::openCamera, enabled = busy == null, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.PhotoCamera, null)
                    Text("  צילום")
                }
                OutlinedButton(
                    onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    enabled = busy == null,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.PhotoCamera, null)
                    Text("  גלריה")
                }
            }
        }
    }
}

/** The receipt while it is read, and then its products to confirm (all checked; uncheck what is not wanted). */
@Composable
fun ReceiptSheet(vm: AppViewModel) {
    val state by vm.receipt.collectAsStateWithLifecycle()
    when (val s = state) {
        null -> Unit
        is AppViewModel.ReceiptState.Reading -> ReadingDialog(s, onCancel = vm::closeReceipt)
        is AppViewModel.ReceiptState.Result -> {
            val snapshot by vm.snapshot.collectAsStateWithLifecycle()
            // the products still needed on the list: confirming checks them off
            val onList = remember(snapshot) {
                snapshot?.lines.orEmpty().filter { it.status == app.necessityq.domain.LineStatus.NEEDED }.map { it.itemId }.toSet()
            }
            ReceiptResultDialog(s, onList, onAdd = { vm.confirmReceipt(s, it) }, onDismiss = vm::closeReceipt)
        }
    }
}

/** The wait: what is being done now, the seconds that passed, and, when it runs long, that it is still working. */
@Composable
private fun ReadingDialog(reading: AppViewModel.ReceiptState.Reading, onCancel: () -> Unit) {
    val stage by reading.stage.collectAsStateWithLifecycle()
    var seconds by remember(reading) { mutableIntStateOf(0) }
    LaunchedEffect(reading) {
        while (true) { delay(1_000); seconds++ }
    }
    val what = when {
        stage == AppViewModel.ReadingStage.PREPARING -> "מכינים את התמונה לשליחה"
        reading.fromLink -> "מורידים את הקבלה מהספק וקוראים את השורות"
        else -> "קוראים את השורות ומתאימים אותן למוצרים"
    }
    val hint = when {
        seconds < 10 -> "בדרך כלל זה לוקח בין 5 ל-20 שניות."
        seconds < 30 -> "עדיין עובדים על זה. קבלה ארוכה לוקחת יותר."
        seconds < 60 -> "השירות עמוס והוא מנסה שוב לבד. אפשר להמתין עוד קצת."
        else -> "זה לוקח יותר מהרגיל. אפשר לבטל ולנסות שוב."
    }
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(Icons.Default.PhotoCamera, null) },
        title = { Text("קורא את הקבלה…") },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator()
                Text(what, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                Text("עברו $seconds שניות", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text("ביטול") } },
    )
}

@Composable
private fun ReceiptResultDialog(
    result: AppViewModel.ReceiptState.Result,
    onList: Set<String>,
    onAdd: (List<ReceiptItem>) -> Unit,
    onDismiss: () -> Unit,
) {
    var chosen by remember(result) { mutableStateOf(result.items.map { it.identity.id }.toSet()) }
    val reading = result.reading
    val title = listOfNotNull(reading.store, reading.date?.let(::dayFirst)).joinToString(" · ").ifEmpty { "קבלה" }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    buildString {
                        append("זה מה שנקרא מהקבלה. מה שמסומן יירשם כנקנה, עם המחיר ששולם")
                        reading.date?.let { append(" ב-${dayFirst(it)}") }
                        append(".")
                        reading.total?.let { append(" סך הקבלה ${Quantity.formatNumber(it)} ₪.") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                val unread = app.necessityq.domain.ReceiptImport.unreadItems(reading)
                if (unread > 0) {
                    // a web receipt shows its first items and a "show more" button: the rest are not in the link
                    Text(
                        "בקבלה ${reading.itemCount} פריטים, אבל נקראו רק ${reading.lines.size}. שאר הפריטים לא נטענו מהקישור. " +
                            "כדי לרשום את כולם: פתחו את הקבלה בדפדפן, לחצו \"הצגת עוד\", וצלמו מסך.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    items(result.items, key = { it.identity.id }) { item ->
                        val on = item.identity.id in chosen
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { chosen = if (on) chosen - item.identity.id else chosen + item.identity.id }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = on, onCheckedChange = null)
                            Box(Modifier.size(10.dp).clip(CircleShape).background(categoryColor(item.identity.category)))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.identity.displayName)
                                if (item.identity.id in onList) {
                                    Text(
                                        "ברשימה: יסומן כנקנה",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                // the line as printed, so a wrong match is recognised
                                if (item.rawName != item.identity.displayName) {
                                    Text(
                                        item.rawName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(item.quantity.format(), style = MaterialTheme.typography.bodySmall)
                                item.price?.let {
                                    Text(
                                        "${Quantity.formatNumber(it)} ₪",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(result.items.filter { it.identity.id in chosen }) },
                enabled = chosen.isNotEmpty(),
            ) { Text(if (chosen.size == result.items.size) "רישום בהיסטוריה" else "רישום ${chosen.size}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ביטול") } },
    )
}

/** `2026-11-27` as `27.11.26`, the way an Israeli receipt writes it. */
private fun dayFirst(isoDate: String): String {
    val parts = isoDate.split("-")
    return if (parts.size == 3) "${parts[2].toIntOrNull() ?: parts[2]}.${parts[1].toIntOrNull() ?: parts[1]}.${parts[0].takeLast(2)}" else isoDate
}
