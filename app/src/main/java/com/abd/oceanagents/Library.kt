package com.abd.oceanagents

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** صف عنصر مكتبة واحد: عنوان + رابط + وقت + زرّا فتح وحذف (الحذف اختياري). */
@Composable
private fun LibraryItemRow(
    title: String,
    url: String,
    time: Long,
    onOpen: () -> Unit,
    onDelete: (() -> Unit)?
) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(url, style = MaterialTheme.typography.bodySmall)
            if (time > 0) {
                Text(formatTime(time), style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpen) { Text(tr("فتح")) }
                if (onDelete != null) {
                    OutlinedButton(onClick = onDelete) { Text(tr("حذف")) }
                }
            }
        }
    }
}

/**
 * شاشة «عرض فايرفوكس» (v1.3) — محور مكتبة واحد على غرار
 * Firefox View: التبويبات المفتوحة + المغلقة مؤخراً +
 * آخر السجل + الإشارات.
 *
 * حدّ صادق: «المغلقة مؤخراً» تسجّل فقط التبويبات المحذوفة
 * من حوار الحذف في المدير — إغلاق كل التبويبات عند الخروج
 * (خيار الإعدادات) لا يُسجَّل.
 */
@Composable
fun FirefoxViewScreen(
    ctx: Context,
    onBack: () -> Unit,
    onOpenTab: (Int) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenLibrary: () -> Unit
) {
    var closed by remember { mutableStateOf(ClosedTabStore.load(ctx)) }
    val openTabs = remember { TabStore.load(ctx) }
    val recentHistory = remember { HistoryStore.load(ctx).take(10) }
    val bookmarks = remember { BookmarkStore.load(ctx).take(10) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("عرض فايرفوكس"), style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = tr("رجوع"))
            }
        }
        OutlinedButton(
            onClick = onOpenLibrary,
            modifier = Modifier.fillMaxWidth()
        ) { Text(tr("فتح المكتبة الكاملة")) }

        FirefoxSectionHeader(tr("التبويبات المفتوحة"), Icons.Filled.Tab)
        if (openTabs.isEmpty()) {
            Text(tr("لا توجد تبويبات مفتوحة."), style = MaterialTheme.typography.bodyMedium)
        }
        openTabs.forEach { tab ->
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(tab.title.ifBlank { tr("تبويب") }, style = MaterialTheme.typography.titleMedium)
                    Text(
                        tab.url + " • " + proxyModeLabel(tab.proxyMode),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = { onOpenTab(tab.id) }) { Text(tr("فتح التبويب")) }
                }
            }
        }

        FirefoxSectionHeader(tr("المغلقة مؤخراً"), Icons.Filled.History)
        if (closed.isEmpty()) {
            Text(
                tr("لا توجد تبويبات مغلقة مسجلة بعد — تُسجَّل هنا التبويبات المحذوفة من المدير."),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        closed.forEach { entry ->
            LibraryItemRow(
                title = entry.title,
                url = entry.url,
                time = entry.time,
                onOpen = { onOpenUrl(entry.url) },
                onDelete = {
                    ClosedTabStore.remove(ctx, entry.url, entry.time)
                    closed = ClosedTabStore.load(ctx)
                }
            )
        }

        FirefoxSectionHeader(tr("آخر السجل"), Icons.Filled.History)
        if (recentHistory.isEmpty()) {
            Text(tr("لا توجد زيارات مسجلة بعد."), style = MaterialTheme.typography.bodyMedium)
        }
        recentHistory.forEach { entry ->
            LibraryItemRow(
                title = entry.title,
                url = entry.url,
                time = entry.time,
                onOpen = { onOpenUrl(entry.url) },
                onDelete = null
            )
        }

        FirefoxSectionHeader(tr("الإشارات"), Icons.Filled.Bookmarks)
        if (bookmarks.isEmpty()) {
            Text(
                tr("لا توجد إشارات بعد — احفظ صفحة من قائمة ⋮ داخل أي تبويب."),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        bookmarks.forEach { entry ->
            LibraryItemRow(
                title = entry.title,
                url = entry.url,
                time = entry.time,
                onOpen = { onOpenUrl(entry.url) },
                onDelete = null
            )
        }
    }
}

/**
 * شاشة «المكتبة» (v1.3) — مدخل واحد لمديري الإشارات
 * والسجل والتنزيلات وقائمة القراءة، مع عدّاد كل قسم.
 */
@Composable
fun LibraryScreen(
    ctx: Context,
    onBack: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenReadingList: () -> Unit
) {
    val bookmarkCount = remember { BookmarkStore.load(ctx).size }
    val historyCount = remember { HistoryStore.load(ctx).size }
    val downloadCount = remember { DownloadStore.load(ctx).size }
    val readingCount = remember { ReadingListStore.load(ctx).size }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("المكتبة"), style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = tr("رجوع"))
            }
        }
        Text(
            tr("كل ما حفظته في المتصفح — إشارات وسجل وتنزيلات وقائمة قراءة — في مكان واحد."),
            style = MaterialTheme.typography.bodyMedium
        )
        FirefoxMenuRow(
            icon = Icons.Filled.Bookmarks,
            title = tr("الإشارات المرجعية"),
            subtitle = trf("%s إشارة", bookmarkCount),
            onClick = onOpenBookmarks
        )
        FirefoxMenuRow(
            icon = Icons.Filled.History,
            title = tr("السجل"),
            subtitle = trf("%s زيارة", historyCount),
            onClick = onOpenHistory
        )
        FirefoxMenuRow(
            icon = Icons.Filled.Download,
            title = tr("التنزيلات"),
            subtitle = trf("%s ملفاً", downloadCount),
            onClick = onOpenDownloads
        )
        FirefoxMenuRow(
            icon = Icons.Filled.LibraryBooks,
            title = tr("قائمة القراءة"),
            subtitle = trf("%s صفحة محفوظة", readingCount),
            onClick = onOpenReadingList
        )
    }
}

/**
 * شاشة قائمة القراءة (v1.3 — بديل Pocket المحلي): بحث +
 * فتح + حذف فوق ReadingListStore. تُحفظ الصفحات من قائمة
 * ⋮ داخل أي تبويب («حفظ في قائمة القراءة»).
 */
@Composable
fun ReadingListScreen(
    ctx: Context,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var entries by remember { mutableStateOf(ReadingListStore.load(ctx)) }
    var query by remember { mutableStateOf("") }
    val shown = entries.filter { entry ->
        query.isBlank() ||
            entry.title.contains(query, ignoreCase = true) ||
            entry.url.contains(query, ignoreCase = true)
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("قائمة القراءة"), style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = tr("رجوع"))
            }
        }
        Text(
            tr("صفحات حفظتها لقراءتها لاحقاً — محلية على جهازك فقط، بلا حساب ولا مزامنة (بديل Pocket)."),
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(tr("بحث في قائمة القراءة")) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(24.dp)
        )
        if (entries.isEmpty()) {
            Text(
                tr("القائمة فارغة — احفظ صفحة من قائمة ⋮ داخل أي تبويب."),
                style = MaterialTheme.typography.bodyMedium
            )
        } else if (shown.isEmpty()) {
            Text(tr("لا نتائج مطابقة لبحثك."), style = MaterialTheme.typography.bodyMedium)
        }
        shown.forEach { entry ->
            LibraryItemRow(
                title = entry.title,
                url = entry.url,
                time = entry.time,
                onOpen = { onOpenUrl(entry.url) },
                onDelete = {
                    ReadingListStore.remove(ctx, entry.url)
                    entries = ReadingListStore.load(ctx)
                }
            )
        }
    }
}
