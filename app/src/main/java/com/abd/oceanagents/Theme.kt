package com.abd.oceanagents

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

/** لوحات ألوان Ocean (v2.3): خمس هويات فاتحة/داكنة
 * تُختار من المدير وتُطبَّق على التطبيق كله فوراً. */
enum class OceanPaletteId(val id: String, val labelAr: String, val descAr: String) {
    OCEAN("ocean", "محيط عميق", "الهوية الأصلية: كحلي وفيروزي وزمردي"),
    SAND("sand", "رمال فاتح", "دافئ رملي بلمسة برتقالية هادئة"),
    NIGHT("night", "ليل داكن", "أسود مزرق عميق لراحة العين ليلاً"),
    EMERALD("emerald", "زمردي", "أخضر غابات غني وفاتح"),
    VIOLET("violet", "بنفسجي", "بنفسجي ملكي بلمسة وردية");

    companion object {
        fun fromId(id: String): OceanPaletteId =
            entries.firstOrNull { it.id == id } ?: OCEAN
    }
}

data class OceanPaletteDef(
    val light: ColorScheme,
    val dark: ColorScheme,
    val heroColors: List<Color>,
    val accentColors: List<Color>,
    val badgeColor: Color,
    val bgLight: List<Color>,
    val bgDark: List<Color>,
    val swatch: List<Color>
)

fun oceanPaletteDef(id: OceanPaletteId): OceanPaletteDef = when (id) {
    OceanPaletteId.OCEAN -> OceanPaletteDef(
        light = LightColors,
        dark = DarkColors,
        heroColors = listOf(
            Color(0xFF041E33), Color(0xFF062A44),
            Color(0xFF0B7285), Color(0xFF0E9594)
        ),
        accentColors = listOf(
            Color(0xFF0B7285), Color(0xFF0E9594), Brand.Green
        ),
        badgeColor = Brand.Green,
        bgLight = listOf(
            Color(0xFFE8F6F5), Color(0xFFF2FAF8), Color.White
        ),
        bgDark = listOf(
            Color(0xFF03121F), Color(0xFF06283D), Color(0xFF0A3448)
        ),
        swatch = listOf(Color(0xFF041E33), Color(0xFF0B7285), Brand.Green)
    )
    OceanPaletteId.SAND -> OceanPaletteDef(
        light = lightColorScheme(
            primary = Color(0xFF9A5B13), onPrimary = Color.White,
            primaryContainer = Color(0xFFF6E3C5),
            onPrimaryContainer = Color(0xFF4A2E05),
            secondary = Color(0xFFB45309), onSecondary = Color.White,
            secondaryContainer = Color(0xFFFDEBD3),
            onSecondaryContainer = Color(0xFF5C3205),
            tertiary = Color(0xFF0F766E), onTertiary = Color.White,
            background = Color(0xFFFBF4E8), onBackground = Color(0xFF33240F),
            surface = Color(0xFFFFFBF2), onSurface = Color(0xFF33240F),
            surfaceVariant = Color(0xFFF1E4CC),
            onSurfaceVariant = Color(0xFF6B5636),
            outline = Color(0xFFC9AE7E), outlineVariant = Color(0xFFE7D6B4),
            error = Brand.Red
        ),
        dark = darkColorScheme(
            primary = Color(0xFFF2C078), onPrimary = Color(0xFF3A2404),
            primaryContainer = Color(0xFF5C3D10),
            onPrimaryContainer = Color(0xFFFBE3BC),
            secondary = Color(0xFFF59E0B), onSecondary = Color(0xFF3A2404),
            secondaryContainer = Color(0xFF4A3008),
            onSecondaryContainer = Color(0xFFFDE68A),
            tertiary = Color(0xFF2DD4BF), onTertiary = Color(0xFF03211D),
            background = Color(0xFF1D1408), onBackground = Color(0xFFF5E9D5),
            surface = Color(0xFF2A1D0D), onSurface = Color(0xFFF5E9D5),
            surfaceVariant = Color(0xFF3D2C16),
            onSurfaceVariant = Color(0xFFD8C39A),
            outline = Color(0xFF7A5C2E), outlineVariant = Color(0xFF57401F),
            error = Color(0xFFFF8A8A)
        ),
        heroColors = listOf(
            Color(0xFF3A2404), Color(0xFF7A4A0E),
            Color(0xFFB45309), Color(0xFFD97706)
        ),
        accentColors = listOf(
            Color(0xFFB45309), Color(0xFFD97706), Color(0xFFF59E0B)
        ),
        badgeColor = Color(0xFFD97706),
        bgLight = listOf(
            Color(0xFFFBF0DC), Color(0xFFFDF7EA), Color.White
        ),
        bgDark = listOf(
            Color(0xFF170F05), Color(0xFF2A1D0D), Color(0xFF3D2C16)
        ),
        swatch = listOf(Color(0xFF7A4A0E), Color(0xFFD97706), Color(0xFFF2C078))
    )
    OceanPaletteId.NIGHT -> OceanPaletteDef(
        light = lightColorScheme(
            primary = Color(0xFF1E3A8A), onPrimary = Color.White,
            primaryContainer = Color(0xFFDCE6FB),
            onPrimaryContainer = Color(0xFF0B1E4B),
            secondary = Color(0xFF334155), onSecondary = Color.White,
            secondaryContainer = Color(0xFFE2E8F0),
            onSecondaryContainer = Color(0xFF1E293B),
            tertiary = Color(0xFF0369A1), onTertiary = Color.White,
            background = Color(0xFFF1F5F9), onBackground = Color(0xFF0F172A),
            surface = Color(0xFFFFFFFF), onSurface = Color(0xFF0F172A),
            surfaceVariant = Color(0xFFE2E8F0),
            onSurfaceVariant = Color(0xFF475569),
            outline = Color(0xFF94A3B8), outlineVariant = Color(0xFFCBD5E1),
            error = Brand.Red
        ),
        dark = darkColorScheme(
            primary = Color(0xFF93C5FD), onPrimary = Color(0xFF0B1E4B),
            primaryContainer = Color(0xFF1E3A8A),
            onPrimaryContainer = Color(0xFFDBEAFE),
            secondary = Color(0xFF94A3B8), onSecondary = Color(0xFF0F172A),
            secondaryContainer = Color(0xFF1E293B),
            onSecondaryContainer = Color(0xFFE2E8F0),
            tertiary = Color(0xFF38BDF8), onTertiary = Color(0xFF04263B),
            background = Color(0xFF020617), onBackground = Color(0xFFE2E8F0),
            surface = Color(0xFF0B1220), onSurface = Color(0xFFE2E8F0),
            surfaceVariant = Color(0xFF16213A),
            onSurfaceVariant = Color(0xFFA8B8CC),
            outline = Color(0xFF334155), outlineVariant = Color(0xFF1E293B),
            error = Color(0xFFFF8A8A)
        ),
        heroColors = listOf(
            Color(0xFF020617), Color(0xFF0B1E4B),
            Color(0xFF1E3A8A), Color(0xFF0369A1)
        ),
        accentColors = listOf(
            Color(0xFF1E3A8A), Color(0xFF0369A1), Color(0xFF38BDF8)
        ),
        badgeColor = Color(0xFF2563EB),
        bgLight = listOf(
            Color(0xFFE8EEF7), Color(0xFFF4F7FC), Color.White
        ),
        bgDark = listOf(
            Color(0xFF01040F), Color(0xFF0B1220), Color(0xFF16213A)
        ),
        swatch = listOf(Color(0xFF020617), Color(0xFF1E3A8A), Color(0xFF93C5FD))
    )
    OceanPaletteId.EMERALD -> OceanPaletteDef(
        light = lightColorScheme(
            primary = Color(0xFF065F46), onPrimary = Color.White,
            primaryContainer = Color(0xFFCFF5E3),
            onPrimaryContainer = Color(0xFF043B2C),
            secondary = Brand.GreenDark, onSecondary = Color.White,
            secondaryContainer = Color(0xFFD9F5E7),
            onSecondaryContainer = Color(0xFF064E3B),
            tertiary = Color(0xFF15803D), onTertiary = Color.White,
            background = Color(0xFFEFFAF3), onBackground = Color(0xFF0C2B1E),
            surface = Color(0xFFFBFFFC), onSurface = Color(0xFF0C2B1E),
            surfaceVariant = Color(0xFFD9F0E2),
            onSurfaceVariant = Color(0xFF3F6350),
            outline = Color(0xFF93C5A8), outlineVariant = Color(0xFFBFE6D2),
            error = Brand.Red
        ),
        dark = darkColorScheme(
            primary = Color(0xFF34D399), onPrimary = Color(0xFF03261B),
            primaryContainer = Color(0xFF0B3D2C),
            onPrimaryContainer = Color(0xFFA7F3D0),
            secondary = Brand.Green, onSecondary = Color(0xFF04261B),
            secondaryContainer = Color(0xFF0F3D2E),
            onSecondaryContainer = Color(0xFFA7F3D0),
            tertiary = Color(0xFF4ADE80), onTertiary = Color(0xFF052E16),
            background = Color(0xFF04150E), onBackground = Color(0xFFE2F5EA),
            surface = Color(0xFF0A2418), onSurface = Color(0xFFE2F5EA),
            surfaceVariant = Color(0xFF123626),
            onSurfaceVariant = Color(0xFFA8CDB8),
            outline = Color(0xFF2A5A42), outlineVariant = Color(0xFF1B4230),
            error = Color(0xFFFF8A8A)
        ),
        heroColors = listOf(
            Color(0xFF03261B), Color(0xFF065F46),
            Color(0xFF059669), Brand.Green
        ),
        accentColors = listOf(
            Color(0xFF065F46), Color(0xFF059669), Brand.Green
        ),
        badgeColor = Color(0xFF059669),
        bgLight = listOf(
            Color(0xFFE4F6EC), Color(0xFFF2FBF5), Color.White
        ),
        bgDark = listOf(
            Color(0xFF03100A), Color(0xFF0A2418), Color(0xFF123626)
        ),
        swatch = listOf(Color(0xFF065F46), Color(0xFF059669), Color(0xFF6EE7B7))
    )
    OceanPaletteId.VIOLET -> OceanPaletteDef(
        light = lightColorScheme(
            primary = Color(0xFF6D28D9), onPrimary = Color.White,
            primaryContainer = Color(0xFFE9E2FC),
            onPrimaryContainer = Color(0xFF2E1065),
            secondary = Color(0xFF9333EA), onSecondary = Color.White,
            secondaryContainer = Color(0xFFF3E8FF),
            onSecondaryContainer = Color(0xFF581C87),
            tertiary = Color(0xFFDB2777), onTertiary = Color.White,
            background = Color(0xFFF7F3FD), onBackground = Color(0xFF241239),
            surface = Color(0xFFFEFBFF), onSurface = Color(0xFF241239),
            surfaceVariant = Color(0xFFEBE2F9),
            onSurfaceVariant = Color(0xFF5F4B7A),
            outline = Color(0xFFB79CE0), outlineVariant = Color(0xFFDCCBF3),
            error = Brand.Red
        ),
        dark = darkColorScheme(
            primary = Color(0xFFC4B5FD), onPrimary = Color(0xFF2E1065),
            primaryContainer = Color(0xFF4C1D95),
            onPrimaryContainer = Color(0xFFEDE9FE),
            secondary = Color(0xFFD8B4FE), onSecondary = Color(0xFF3B0764),
            secondaryContainer = Color(0xFF581C87),
            onSecondaryContainer = Color(0xFFF3E8FF),
            tertiary = Color(0xFFF9A8D4), onTertiary = Color(0xFF500724),
            background = Color(0xFF120826), onBackground = Color(0xFFF1EAFE),
            surface = Color(0xFF1E1038), onSurface = Color(0xFFF1EAFE),
            surfaceVariant = Color(0xFF2E1B52),
            onSurfaceVariant = Color(0xFFC4B3E0),
            outline = Color(0xFF5B4390), outlineVariant = Color(0xFF3E2A66),
            error = Color(0xFFFF8A8A)
        ),
        heroColors = listOf(
            Color(0xFF2E1065), Color(0xFF4C1D95),
            Color(0xFF7C3AED), Color(0xFF9333EA)
        ),
        accentColors = listOf(
            Color(0xFF6D28D9), Color(0xFF9333EA), Color(0xFFDB2777)
        ),
        badgeColor = Color(0xFF7C3AED),
        bgLight = listOf(
            Color(0xFFF0E9FB), Color(0xFFF8F4FE), Color.White
        ),
        bgDark = listOf(
            Color(0xFF0D0520), Color(0xFF1E1038), Color(0xFF2E1B52)
        ),
        swatch = listOf(Color(0xFF4C1D95), Color(0xFF9333EA), Color(0xFFF9A8D4))
    )
}

/** لوحة الألوان الحالية — حالة Compose تُقرأ عند إقلاع كل
 * نشاط من الإعدادات، وتغييرها يعيد تلوين التطبيق فوراً. */
object OceanPrefs {
    var palette by mutableStateOf(OceanPaletteId.OCEAN)

    fun load(ctx: Context) {
        palette = OceanPaletteId.fromId(AppSettings.load(ctx).palette)
    }

    fun set(ctx: Context, id: OceanPaletteId) {
        palette = id
        AppSettings.save(ctx, AppSettings.load(ctx).copy(palette = id.id))
    }
}

@Composable
fun AppTheme(dark: Boolean, textScale: Float = 1f, content: @Composable () -> Unit) {
    val def = oceanPaletteDef(OceanPrefs.palette)
    MaterialTheme(
        colorScheme = if (dark) def.dark else def.light,
        shapes = AppShapes,
        typography = oceanTypography(textScale),
        content = content
    )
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
