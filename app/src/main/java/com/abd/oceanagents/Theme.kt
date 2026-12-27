package com.abd.oceanagents

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** هوية بصرية ثابتة (v2.1 — عمق المحيط): كحلي عميق ← فيروزي
 * ← زمردي العلامة #10B981، أسطح زجاجية فاتحة/داكنة، زوايا
 * واسعة، وعناوين أثقل. نظام التصميم الواحد (مصدر الحقيقة
 * الوحيد للألوان والخطوط والزوايا) — FirefoxTheme.kt غلاف
 * رقيق يفوّض إلى AppTheme، ومكونات العمق والموجات والزجاج
 * في OceanDesign.kt. */
object Brand {
    val Green = Color(0xFF10B981)
    val GreenDark = Color(0xFF0B8A60)
    val Amber = Color(0xFFD99A2B)
    val Red = Color(0xFFD64545)
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF075E63), onPrimary = Color.White,
    primaryContainer = Color(0xFFD7F2EC), onPrimaryContainer = Color(0xFF043B3E),
    secondary = Brand.GreenDark, onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F5EC), onSecondaryContainer = Color(0xFF064E3B),
    tertiary = Color(0xFF0891B2), onTertiary = Color.White,
    background = Color(0xFFEFF7F6), onBackground = Color(0xFF0B2233),
    surface = Color(0xFFFBFEFE), onSurface = Color(0xFF0B2233),
    surfaceVariant = Color(0xFFDDEEEB), onSurfaceVariant = Color(0xFF3D5A66),
    outline = Color(0xFF9FC6C2), outlineVariant = Color(0xFFCBE4E0),
    error = Brand.Red
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF2DD4BF), onPrimary = Color(0xFF03211D),
    primaryContainer = Color(0xFF0B3D4A), onPrimaryContainer = Color(0xFFBFEFE6),
    secondary = Brand.Green, onSecondary = Color(0xFF04261B),
    secondaryContainer = Color(0xFF0F3D2E), onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = Color(0xFF38BDF8), onTertiary = Color(0xFF04263B),
    background = Color(0xFF04141F), onBackground = Color(0xFFE6F4F1),
    surface = Color(0xFF0A2233), onSurface = Color(0xFFE6F4F1),
    surfaceVariant = Color(0xFF10314A), onSurfaceVariant = Color(0xFFA8C6CE),
    outline = Color(0xFF2A5A6E), outlineVariant = Color(0xFF1B4256),
    error = Color(0xFFFF8A8A)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

/** أنماط النص الموحّدة: أحجام فايرفوكس (عناوين 16sp
 * متوسطة، نص 14sp) مع عناوين أثقل من Brand — مضروبة في
 * مقياس نص المدير (إعداد إمكانية الوصول) عند تمريره. */
fun oceanTypography(scale: Float): Typography {
    val base = Typography()
    return Typography(
        headlineMedium = base.headlineMedium.copy(fontSize = 22.sp * scale, fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontSize = 18.sp * scale, fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontSize = 18.sp * scale, fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontSize = 16.sp * scale, fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontSize = 15.sp * scale, fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(fontSize = 15.sp * scale),
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp * scale),
        bodySmall = base.bodySmall.copy(fontSize = 13.sp * scale),
        labelLarge = base.labelLarge.copy(fontSize = 14.sp * scale, fontWeight = FontWeight.Medium),
        labelMedium = base.labelMedium.copy(fontSize = 13.sp * scale),
        labelSmall = base.labelSmall.copy(fontSize = 12.sp * scale)
    )
}

@Composable
fun AppTheme(dark: Boolean, textScale: Float = 1f, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, shapes = AppShapes, typography = oceanTypography(textScale), content = content)
}

/** بطاقة مسطّحة بخلفية رمادية فاتحة وحد رفيع، بديلة عن Card الافتراضية. */
@Composable
fun SoftCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(0.dp),
        content = content
    )
}

/** نقطة حالة ملوّنة. */
@Composable
fun StatusDot(color: Color, size: Int = 10) {
    Box(Modifier.size(size.dp).background(color, CircleShape))
}

/** أيقونة دائرية بحرف المزوّد (مثل شارات الكتالوج). */
@Composable
fun ProviderBadge(label: String, size: Int = 40) {
    Box(
        Modifier.size(size.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(label.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = Brand.GreenDark)
    }
}
