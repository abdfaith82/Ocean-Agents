package com.abd.oceanagents

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sin

/** هوية المحيط البصرية (v2.1): عمق مرسوم بالكود — تدرج
 * كحلي عميق ← فيروزي ← زمردي العلامة #10B981، موجات
 * مرسومة بمسارات Compose، وبطاقات زجاجية (سطح شفاف جزئياً
 * + حد رفيع + ظل ناعم). لا صور خارجية ولا bitmaps ثقيلة:
 * «الواقعية» هنا عمق وزجاج وتدرج، لا خامات فوتوغرافية. */
/** إصدار التطبيق المعروض بشارة أعلى الواجهة (قاعدة عبد
 * 2026-12-27: علامة إصدار واضحة أعلى كل تطبيق). */
const val OCEAN_VERSION = "2.3"

object OceanPalette {
    val DeepNavy = Color(0xFF041E33)
    val Abyss = Color(0xFF062A44)
    val Teal = Color(0xFF0B7285)
    val Lagoon = Color(0xFF0E9594)
    val Emerald = Color(0xFF10B981)
    val Foam = Color(0xFFE6FFFA)
    val Mist = Color(0xFFBFEFE6)

    /** تدرج الترويسة حسب لوحة الألوان المختارة (v2.3). */
    val heroGradient: Brush
        @Composable get() = Brush.linearGradient(
            colors = oceanPaletteDef(OceanPrefs.palette).heroColors,
            start = Offset(0f, 0f),
            end = Offset(900f, 700f)
        )

    val accentGradient: Brush
        @Composable get() = Brush.horizontalGradient(
            colors = oceanPaletteDef(OceanPrefs.palette).accentColors
        )

    val badgeColor: Color
        @Composable get() = oceanPaletteDef(OceanPrefs.palette).badgeColor
}

/** موجات محيط مرسومة: ثلاث طبقات جيبية بشفافيات متدرجة
 * أسفل الترويسة تعطي إحساس العمق دون أي صورة. */
@Composable
fun OceanWaves(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val layers = listOf(
            Triple(0.16f, 10f, 0.55f),
            Triple(0.28f, 14f, 0.38f),
            Triple(0.45f, 18f, 0.22f)
        )
        layers.forEachIndexed { index, (alpha, amplitude, phase) ->
            val path = Path()
            val baseY = size.height * (0.45f + index * 0.18f)
            path.moveTo(0f, size.height)
            var x = 0f
            while (x <= size.width) {
                val y = baseY + sin((x / size.width) * 6.28f * 1.6f + phase * 6.28f) * amplitude
                path.lineTo(x, y)
                x += 8f
            }
            path.lineTo(size.width, size.height)
            path.close()
            drawPath(path, OceanPalette.Foam.copy(alpha = alpha))
        }
        // فقاعات عمق خفيفة.
        val bubbles = listOf(
            Triple(0.12f, 0.30f, 5f),
            Triple(0.30f, 0.18f, 3.5f),
            Triple(0.72f, 0.26f, 6f),
            Triple(0.88f, 0.14f, 4f),
            Triple(0.55f, 0.36f, 3f)
        )
        bubbles.forEach { (fx, fy, r) ->
            drawCircle(
                OceanPalette.Foam.copy(alpha = 0.35f),
                radius = r,
                center = Offset(size.width * fx, size.height * fy)
            )
        }
    }
}

/** ترويسة بطولية: عنوان كبير + عنوان عربي + سطر تعريفي،
 * فوق تدرج عمق وموجات. اسم المشغّل يبقى «Ocean Agents»
 * كما هو — الجاذبية داخل التطبيق. */
@Composable
fun OceanHeroHeader(
    title: String,
    subtitle: String,
    tagline: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Box(
        modifier
            .fillMaxWidth()
            .shadow(10.dp, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .background(OceanPalette.heroGradient)
    ) {
        OceanWaves(
            Modifier.fillMaxWidth()
                .height(if (compact) 118.dp else 168.dp)
        )
        Column(
            Modifier.padding(
                horizontal = 20.dp,
                vertical = if (compact) 16.dp else 22.dp
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(OceanPalette.badgeColor.copy(alpha = 0.92f))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    trf("الإصدار %s", OCEAN_VERSION),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                title,
                color = Color.White,
                fontSize = if (compact) 26.sp else 34.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp
            )
            Text(
                subtitle,
                color = OceanPalette.Mist,
                fontSize = if (compact) 17.sp else 20.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                tagline,
                color = OceanPalette.Foam.copy(alpha = 0.88f),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

/** بطاقة زجاجية: سطح شفاف جزئياً فوق خلفية الشاشة + حد
 * فيروزي رفيع + ظل ناعم وزوايا واسعة. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    val colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)
    )
    val borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = modifier.shadow(6.dp, shape)
                .border(1.dp, borderColor, shape),
            shape = shape,
            colors = colors,
            elevation = CardDefaults.cardElevation(0.dp)
        ) { content() }
    } else {
        Card(
            modifier = modifier.shadow(6.dp, shape)
                .border(1.dp, borderColor, shape),
            shape = shape,
            colors = colors,
            elevation = CardDefaults.cardElevation(0.dp)
        ) { content() }
    }
}

/** خلفية شاشة بتدرج بحري خفيف (فاتح وداكن) تُركَّب خلف
 * المحتوى — عمق دون إضعاف قراءة النص. */
@Composable
fun OceanScreenBackground(
    dark: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val def = oceanPaletteDef(OceanPrefs.palette)
    val brush = Brush.verticalGradient(if (dark) def.bgDark else def.bgLight)
    Box(modifier.background(brush)) { content() }
}
