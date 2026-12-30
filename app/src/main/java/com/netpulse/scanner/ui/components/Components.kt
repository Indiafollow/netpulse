package com.netpulse.scanner.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.TabletMac
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.netpulse.scanner.data.DeviceCategory
import com.netpulse.scanner.data.PortRisk
import com.netpulse.scanner.data.TrustStatus
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens

@Composable
fun NetPulseLogoMark(
    size: Dp = 32.dp,
    badgeBackground: Boolean = true
) {
    val c = NetPulseThemeTokens.colors
    Box(
        modifier = Modifier
            .size(size)
            .then(
                if (badgeBackground) {
                    Modifier
                        .clip(RoundedCornerShape(size * 0.26f))
                        .background(if (c.isDark) Color(0xFF1D2736) else Color(0xFF0F172A))
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(if (badgeBackground) size * 0.68f else size)) {
            val w = this.size.width
            val cx = w / 2f
            val cy = w / 2f
            val rOuter = w * 0.39f
            val rInner = w * 0.22f
            val strokeOuter = w * 0.095f
            val strokeInner = w * 0.082f

            // Main outer arc (white)
            drawArc(
                color = Color(0xFFF8FAFC),
                startAngle = 25f,
                sweepAngle = 235f,
                useCenter = false,
                topLeft = Offset(cx - rOuter, cy - rOuter),
                size = Size(rOuter * 2, rOuter * 2),
                style = Stroke(width = strokeOuter, cap = StrokeCap.Round)
            )
            // Signal accent arc (blue)
            drawArc(
                color = Color(0xFF3B82F6),
                startAngle = -68f,
                sweepAngle = 68f,
                useCenter = false,
                topLeft = Offset(cx - rOuter, cy - rOuter),
                size = Size(rOuter * 2, rOuter * 2),
                style = Stroke(width = strokeOuter, cap = StrokeCap.Round)
            )
            // Inner upper-right telemetry arc
            drawArc(
                color = Color(0xFF60A5FA),
                startAngle = -90f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(cx - rInner, cy - rInner),
                size = Size(rInner * 2, rInner * 2),
                style = Stroke(width = strokeInner, cap = StrokeCap.Round)
            )
            // Inner lower-left counter arc
            drawArc(
                color = Color(0xFFCBD5E1),
                startAngle = 90f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(cx - rInner, cy - rInner),
                size = Size(rInner * 2, rInner * 2),
                style = Stroke(width = strokeInner, cap = StrokeCap.Round)
            )
            // Center core dot
            drawCircle(color = Color.White, radius = w * 0.088f, center = Offset(cx, cy))
            // Outer satellite node
            drawCircle(
                color = Color(0xFF60A5FA),
                radius = w * 0.056f,
                center = Offset(cx + rOuter * 0.80f, cy - rOuter * 0.82f)
            )
        }
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = NetPulseThemeTokens.colors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick)
                else Modifier
            ),
        shape = RoundedCornerShape(16.dp),
        color = c.card,
        border = BorderStroke(1.dp, c.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val c = NetPulseThemeTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = c.textSecondary,
            fontWeight = FontWeight.SemiBold
        )
        if (actionLabel != null && onAction != null) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = c.accent,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    textColor: Color,
    backgroundColor: Color,
    leadingDot: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(backgroundColor)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingDot) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(textColor)
            )
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun TrustPill(status: TrustStatus) {
    val c = NetPulseThemeTokens.colors
    when (status) {
        TrustStatus.TRUSTED -> StatusPill("Trusted", c.positive, c.positiveSoft)
        TrustStatus.FAMILY -> StatusPill("Family", c.accent, c.accentSoft)
        TrustStatus.GUEST -> StatusPill("Guest", c.textSecondary, c.surfaceSubtle)
        TrustStatus.SUSPICIOUS -> StatusPill("Suspicious", c.danger, c.dangerSoft)
        TrustStatus.UNKNOWN -> StatusPill("New", c.warning, c.warningSoft)
    }
}

@Composable
fun RiskPill(risk: PortRisk) {
    val c = NetPulseThemeTokens.colors
    when (risk) {
        PortRisk.HIGH -> StatusPill("High Risk", c.danger, c.dangerSoft)
        PortRisk.MEDIUM -> StatusPill("Medium", c.warning, c.warningSoft)
        PortRisk.LOW -> StatusPill("Low", c.positive, c.positiveSoft)
    }
}

fun categoryIcon(category: DeviceCategory): ImageVector = when (category) {
    DeviceCategory.ROUTER -> Icons.Rounded.Router
    DeviceCategory.PHONE -> Icons.Rounded.Smartphone
    DeviceCategory.TABLET -> Icons.Rounded.TabletMac
    DeviceCategory.LAPTOP_PC -> Icons.Rounded.Computer
    DeviceCategory.SMART_TV -> Icons.Rounded.Cast
    DeviceCategory.CAMERA -> Icons.Rounded.Videocam
    DeviceCategory.PRINTER -> Icons.Rounded.Print
    DeviceCategory.IOT -> Icons.Rounded.Memory
    DeviceCategory.SPEAKER -> Icons.Rounded.Speaker
    DeviceCategory.CONSOLE -> Icons.Rounded.SportsEsports
    DeviceCategory.NAS_SERVER -> Icons.Rounded.Dns
    DeviceCategory.UNKNOWN -> Icons.Rounded.DevicesOther
}

@Composable
fun DeviceIconBadge(
    category: DeviceCategory,
    isOnline: Boolean,
    isGateway: Boolean = false,
    size: Dp = 42.dp
) {
    val c = NetPulseThemeTokens.colors
    val bg = when {
        !isOnline -> c.surfaceSubtle
        isGateway -> c.accentSoft
        category == DeviceCategory.CAMERA -> c.warningSoft
        else -> c.surfaceSubtle
    }
    val tint = when {
        !isOnline -> c.textMuted
        isGateway -> c.accent
        category == DeviceCategory.CAMERA -> c.warning
        else -> c.textPrimary
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, if (isGateway && isOnline) c.accent.copy(alpha = 0.28f) else c.border, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = categoryIcon(category),
            contentDescription = category.label,
            tint = tint,
            modifier = Modifier.size(size * 0.50f)
        )
    }
}

@Composable
fun LatencySparkline(
    values: List<Int>,
    modifier: Modifier = Modifier,
    lineColor: Color = NetPulseThemeTokens.colors.accent
) {
    val c = NetPulseThemeTokens.colors
    if (values.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(c.surfaceSubtle),
            contentAlignment = Alignment.Center
        ) {
            Text("No latency samples yet", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
        }
        return
    }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
    ) {
        val maxVal = (values.maxOrNull() ?: 20).coerceAtLeast(10).toFloat()
        val minVal = 0f
        val stepX = if (values.size == 1) size.width else size.width / (values.size - 1).toFloat()
        val padTop = 6f
        val padBottom = 6f
        val chartH = size.height - padTop - padBottom

        // subtle horizontal baseline
        drawLine(
            color = c.border,
            start = Offset(0f, size.height - padBottom),
            end = Offset(size.width, size.height - padBottom),
            strokeWidth = 1.5f
        )

        val linePath = Path()
        val fillPath = Path()

        values.forEachIndexed { i, v ->
            val x = i * stepX
            val norm = ((v - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
            val y = padTop + chartH * (1f - norm)
            if (i == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height - padBottom)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (i == values.lastIndex) {
                fillPath.lineTo(x, size.height - padBottom)
                fillPath.close()
            }
        }

        if (values.size > 1) {
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.22f), lineColor.copy(alpha = 0.0f))
                )
            )
            drawPath(
                path = linePath,
                color = lineColor,
                style = Stroke(width = 3.2f, cap = StrokeCap.Round)
            )
        }
        val lastNorm = ((values.last() - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
        val lastX = if (values.size == 1) size.width / 2f else (values.size - 1) * stepX
        val lastY = padTop + chartH * (1f - lastNorm)
        drawCircle(color = lineColor, radius = 5.5f, center = Offset(lastX, lastY))
        drawCircle(color = c.card, radius = 2.6f, center = Offset(lastX, lastY))
    }
}

@Composable
fun PrecisionGauge(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 10.dp,
    content: @Composable () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val stroke = strokeWidth.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = c.surfaceSubtle,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = color,
                startAngle = 135f,
                sweepAngle = 270f * progress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        content()
    }
}

@Composable
fun ActiveScanIndicator(size: Dp = 18.dp, color: Color = NetPulseThemeTokens.colors.accent) {
    val transition = rememberInfiniteTransition(label = "scanSpin")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "angle"
    )
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 2.4.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
        drawArc(
            color = color.copy(alpha = 0.2f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke)
        )
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 95f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun KeyValueRow(
    label: String,
    value: String,
    tabular: Boolean = true,
    valueColor: Color? = null
) {
    val c = NetPulseThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = c.textMuted
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = if (tabular) "tnum" else null
            ),
            color = valueColor ?: c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
