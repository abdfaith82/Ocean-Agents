package com.abd.oceanagents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * ثيم فايرفوكس (v1.3 — موحّد).
 *
 * كانت هنا لوحة فايرفوكس أندرويد (أزرق #0060DF وبنفسجي
 * #9059FF وخلفيات #F9F9FB/#2B2A33) موازية للوحة Brand
 * الخضراء في Theme.kt — مصدرا حقيقة متناقضان منذ v1.0.
 * الآن مصدر الحقيقة واحد: Theme.kt (Brand). هذا الملف
 * غلاف رقيق: FirefoxTheme() يفوّض إلى AppTheme()،
 * وأسماء FirefoxColors أسماء مستعارة لقيم Brand نفسها
 * حتى لا ينكسر أي استدعاء قديم. الهوية الخضراء هي
 * هوية التطبيق في كل الشاشات.
 */
object FirefoxColors {
    val LightBackground = Color(0xFFFFFFFF)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceVariant = Color(0xFFF3F4F6)
    val LightOnSurface = Color(0xFF111827)
    val LightSecondaryText = Color(0xFF4B5563)
    val LightDivider = Color(0xFFD1D5DB)
    val DarkBackground = Color(0xFF0B0B0C)
    val DarkSurface = Color(0xFF0B0B0C)
    val DarkSurfaceVariant = Color(0xFF1A1B1E)
    val DarkOnSurface = Color(0xFFF3F4F6)
    val DarkSecondaryText = Color(0xFF9CA3AF)
    val DarkDivider = Color(0xFF3A3C41)
    val FirefoxBlue = Brand.GreenDark
    val FirefoxBlueDark = Brand.Green
    val FirefoxPurple = Brand.GreenDark
    val FirefoxPurpleDark = Brand.Green
    val SuccessGreen = Brand.GreenDark
    val WarningAmber = Brand.Amber
}

/** غلاف الثيم: يفوّض إلى نظام التصميم الموحّد في Theme.kt
 * (ألوان Brand + أشكال مستديرة + أنماط oceanTypography) مع
 * مقياس نص المدير. التوقيع كما قبل حتى لا تتغير أي شاشة. */
@Composable
fun FirefoxTheme(
    darkTheme: Boolean,
    textScale: Float = 1f,
    content: @Composable () -> Unit
) {
    AppTheme(dark = darkTheme, textScale = textScale, content = content)
}

/** شارة عدّاد التبويبات بأسلوب فايرفوكس (v1.9): مربع
 * مستدير 8dp بخلفية سطح ثانوية يحمل العدّاد («3/6») —
 * بديل نص «3/6» العاري في v1.4–v1.8. */
@Composable
fun FirefoxTabCountBadge(countText: String) {
    Box(
        Modifier.background(
            MaterialTheme.colorScheme.surfaceVariant,
            RoundedCornerShape(8.dp)
        ).padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(countText, style = MaterialTheme.typography.titleMedium)
    }
}

/** عنوان قسم بأسلوب فايرفوكس (v1.9): أيقونة متجهة زرقاء +
 * عنوان + فاصل — يوحّد عناوين أقسام الإعدادات والمدير
 * والمتجر بدل نصوص عناوين مبعثرة بلا فاصل. */
@Composable
fun FirefoxSectionHeader(title: String, icon: ImageVector? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}

/** صف قائمة بأسلوب فايرفوكس: أيقونة متجهة + عنوان + وصف
 * رمادي + محتوى لاحق (حبة تبديل أو سهم). النقرة اختيارية.
 * v1.9: الأيقونة ImageVector بدل حرف نصي (★/◍/⌕…) — الحروف
 * النصية كانت تعتمد على الخط وتظهر بأحجام غير متسقة. */
@Composable
fun FirefoxMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: (() -> Unit)?,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(end = 12.dp).size(24.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) trailing()
    }
}

/** حبة تبديل بأسلوب فايرفوكس: «Off» رمادية أو «مفعّل» خضراء. */
@Composable
fun FirefoxTogglePill(checked: Boolean, onClick: () -> Unit) {
    val bg = if (checked) FirefoxColors.FirefoxBlue
    else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (checked) Color.White else MaterialTheme.colorScheme.onSurface
    Box(
        Modifier.background(bg, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (checked) "مفعّل" else "Off",
            color = fg,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

/** زر فعل في صف أفعال القائمة: أيقونة فوق تسمية، بأسلوب
 * صف رجوع/تقدم/مشاركة/تحديث في فايرفوكس. v1.9: أيقونة
 * متجهة بدل حرف نصي (←/→/↗/↻…). */
@Composable
fun FirefoxMenuAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(
        Modifier.clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        val color = if (enabled) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.onSurfaceVariant
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = color)
    }
}
