package com.walid.chat.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.SafeIntentHelper
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private val LOCAL_PDF_PATH_REGEX = Regex("(lessons|devoirs|extras)/[A-Za-z0-9_-]+/[a-z]+[.]pdf")
private val ALLOWED_PDF_HOSTS = listOf("www.alloschool.com", "moutamadris.ma")
private const val MAX_PDF_BYTES = 12 * 1024 * 1024

private fun pdfBytes(ctx: Context, path: String): ByteArray {
    val data = if (!path.startsWith("https://")) {
        require(path.matches(LOCAL_PDF_PATH_REGEX)) { "Invalid local PDF path" }
        ctx.assets.open("academy/pdf-v3/$path").use { it.readBytes() }
    } else {
        val url = URL(path)
        require(url.host in ALLOWED_PDF_HOSTS && url.port == -1 && url.userInfo == null) {
            "Disallowed PDF host"
        }
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12000
            connection.readTimeout = 20000
            require(connection.responseCode == 200) { "Unexpected HTTP status" }
            connection.inputStream.use { input ->
                val buf = ByteArray(8192)
                val out = ByteArrayOutputStream()
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    require(out.size() + n <= MAX_PDF_BYTES) { "PDF exceeds maximum size" }
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }
    require(data.size >= 5 && String(data, 0, 5, Charsets.US_ASCII) == "%PDF-") {
        "Invalid PDF header"
    }
    return data
}

private fun pdfTagKey(path: String): String =
    path.replace(Regex("[^A-Za-z0-9_-]"), "_").takeLast(48)

@Composable
internal fun ImiPdfRow(
    title: String,
    file: String,
    answer: String?,
    original: (() -> Unit)? = null,
    badge: String? = null,
    cardTestTag: String? = null
) {
    val ctx = LocalContext.current
    val ar = LocalAppLanguage.current.isRtl
    val scope = rememberCoroutineScope()
    var preview by rememberSaveable(file) { mutableStateOf<String?>(null) }
    var pending by rememberSaveable(file) { mutableStateOf<String?>(null) }
    val error = if (ar) "تعذر فتح الملف أو حفظه" else "Échec de l’ouverture ou de la sauvegarde"
    val isExternal = file.startsWith("https://")
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val path = pending
        pending = null
        if (uri != null && path != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val bytes = pdfBytes(ctx, path)
                        checkNotNull(ctx.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                    }
                    Toast.makeText(
                        ctx,
                        if (ar) "تم حفظ الملف" else "PDF enregistré",
                        Toast.LENGTH_SHORT
                    ).show()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    Toast.makeText(ctx, error, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val surfaceModifier = Modifier
        .fillMaxWidth()
        .then(if (cardTestTag != null) Modifier.testTag(cardTestTag) else Modifier)

    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (isExternal) Teal.copy(alpha = 0.35f) else DividerColor
        ),
        modifier = surfaceModifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background((if (isExternal) Teal else Blue).copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isExternal) Icons.AutoMirrored.Filled.OpenInNew else Icons.Filled.PictureAsPdf,
                        contentDescription = null,
                        tint = if (isExternal) Teal else Blue,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = title,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                    val resolvedBadge = badge ?: if (isExternal) {
                        if (ar) "أرشيف خارجي · يتطلب الإنترنت" else "Archive externe · Internet requis"
                    } else {
                        null
                    }
                    if (resolvedBadge != null) {
                        Surface(
                            color = (if (isExternal) Teal else Blue).copy(alpha = 0.12f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = resolvedBadge,
                                color = if (isExternal) Teal else Blue,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            listOfNotNull(file, answer).forEach { path ->
                val isAnswer = path == answer
                val tagSuffix = pdfTagKey(path)
                val pathExternal = path.startsWith("https://")
                if (isAnswer) {
                    HorizontalDivider(color = DividerColor)
                    Text(
                        text = if (ar) "التصحيح" else "Corrigé",
                        color = Teal,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            if (pathExternal) {
                                if (!SafeIntentHelper.openExternalHttpsUrl(ctx, path)) {
                                    Toast.makeText(ctx, error, Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                preview = path
                            }
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pdf_view_btn_$tagSuffix")
                    ) {
                        Icon(
                            imageVector = if (pathExternal) Icons.AutoMirrored.Filled.OpenInNew else Icons.Filled.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = if (ar) "مشاهدة" else "Voir",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    TextButton(
                        enabled = pending == null,
                        onClick = {
                            pending = path
                            val suggested = if (pathExternal) {
                                "IMI-${path.hashCode().toUInt()}.pdf"
                            } else {
                                path.substringAfter('/').replace('/', '-')
                            }
                            try {
                                save.launch(suggested)
                            } catch (_: Exception) {
                                pending = null
                                Toast.makeText(ctx, error, Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pdf_download_btn_$tagSuffix")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = null,
                            tint = if (pending == null) Teal else TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = if (ar) "تحميل" else "Télécharger",
                            color = if (pending == null) Teal else TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (original != null) {
                HorizontalDivider(color = DividerColor)
                TextButton(
                    onClick = original,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("pdf_text_btn_${pdfTagKey(file)}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Book,
                        contentDescription = null,
                        tint = Blue,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = if (ar) "قراءة النص" else "Lire le texte",
                        color = Blue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    preview?.let { path ->
        ImiLocalPdf(path = path, title = title, ar = ar, close = { preview = null })
    }
}

@Composable
private fun ImiLocalPdf(
    path: String,
    title: String,
    ar: Boolean,
    close: () -> Unit
) {
    val ctx = LocalContext.current
    var index by rememberSaveable(path) { mutableIntStateOf(0) }
    var total by remember(path) { mutableIntStateOf(1) }
    var scale by remember(path) { mutableIntStateOf(1) }
    var retryTick by remember(path) { mutableIntStateOf(0) }
    var page by remember(path) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(path) { mutableStateOf(false) }

    DisposableEffect(path) {
        onDispose { page = null }
    }

    LaunchedEffect(path, index, retryTick) {
        page = null
        failed = false
        val current = index
        try {
            val result = withContext(Dispatchers.IO) {
                val tmp = File.createTempFile("imi-lesson-", ".pdf", ctx.cacheDir)
                try {
                    tmp.writeBytes(pdfBytes(ctx, path))
                    ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                        PdfRenderer(fd).use { renderer ->
                            val safeIndex = current.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                            renderer.openPage(safeIndex).use { p ->
                                val targetHeight = (1200L * p.height / p.width.coerceAtLeast(1))
                                    .toInt()
                                    .coerceIn(1, 2400)
                                val bitmap = Bitmap.createBitmap(1200, targetHeight, Bitmap.Config.ARGB_8888)
                                bitmap.eraseColor(android.graphics.Color.WHITE)
                                p.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                bitmap to renderer.pageCount
                            }
                        }
                    }
                } finally {
                    tmp.delete()
                }
            }
            page = result.first
            total = result.second
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        }
    }

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = SurfaceRaised,
            modifier = Modifier
                .fillMaxSize()
                .testTag("pdf_preview_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(
                        onClick = close,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pdf_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = if (ar) "إغلاق" else "Fermer",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(if (ar) "إغلاق" else "Fermer")
                    }
                    TextButton(
                        enabled = index > 0,
                        onClick = { index-- },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pdf_prev_btn")
                    ) {
                        Text(if (ar) "السابق" else "Préc.")
                    }
                    Text(
                        text = "${index + 1}/$total",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    TextButton(
                        enabled = index + 1 < total,
                        onClick = { index++ },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pdf_next_btn")
                    ) {
                        Text(if (ar) "التالي" else "Suiv.")
                    }
                    TextButton(
                        onClick = { scale = if (scale == 1) 2 else 1 },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pdf_zoom_btn")
                    ) {
                        Text(if (scale == 1) "2×" else "1×", color = Blue, fontWeight = FontWeight.Bold)
                    }
                }
                HorizontalDivider(color = DividerColor)

                val bitmap = page
                when {
                    failed -> Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = ErrorColor,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = if (ar) "تعذرت المعاينة" else "Aperçu indisponible",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedButton(
                                onClick = { retryTick++ },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(if (ar) "إعادة المحاولة" else "Réessayer")
                            }
                        }
                    }

                    bitmap == null -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = Blue)
                    }

                    else -> key(index, scale) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(ImiSurface)
                        ) {
                            val target = maxWidth * scale.toFloat()
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .horizontalScroll(rememberScrollState())
                                    .verticalScroll(rememberScrollState()),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = title,
                                    modifier = Modifier
                                        .width(target)
                                        .aspectRatio(bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
