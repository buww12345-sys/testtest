package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.SensorsOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.modbus.ConnectionState
import com.example.modbus.OperationFeedback
import com.example.modbus.RecipeCurveMath
import com.example.modbus.RecipeStep
import com.example.modbus.RoastEvent
import com.example.modbus.RoastEventType
import com.example.modbus.TelemetrySample
import com.example.ui.theme.AirflowCyan
import com.example.ui.theme.AirflowCyanGlow
import com.example.ui.theme.CarbonVoid
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalGreenDim
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SignalRedDim
import com.example.ui.theme.SignalYellow
import com.example.ui.theme.SignalYellowDim
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.SteelBorderSubtle
import com.example.ui.theme.SteelElevated
import com.example.ui.theme.SteelSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.ThermalAmber
import com.example.ui.theme.ThermalAmberGlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

val EventYellowingColor = Color(0xFFFFD600)
val EventFirstCrackColor = Color(0xFFFF5722)
val EventDropColor = Color(0xFF00E676)

fun colorForRoastEvent(type: RoastEventType): Color = when (type) {
    RoastEventType.YELLOWING -> EventYellowingColor
    RoastEventType.FIRST_CRACK -> EventFirstCrackColor
    RoastEventType.DROP -> EventDropColor
}

fun formatDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "%02d:%02d".format(mins, secs)
}

fun formatDateTime(ms: Long): String {
    val formatter = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())
    return formatter.format(Date(ms))
}

@Composable
fun IndustrialCard(
    modifier: Modifier = Modifier,
    containerColor: Color = SteelSurface,
    borderColor: Color = SteelBorder,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun StatusHeaderBar(
    connectionState: ConnectionState,
    activePulseLabel: String?,
    feedback: OperationFeedback? = null,
    onQuickAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (dotColor, bgColor, label) = when (connectionState) {
        is ConnectionState.Connected -> {
            if (connectionState.isSimulated) {
                Triple(SignalYellow, SignalYellowDim, "示範模式")
            } else {
                Triple(SignalGreen, SignalGreenDim, "已連線")
            }
        }
        is ConnectionState.Connecting -> Triple(SignalYellow, SignalYellowDim, "連線中…")
        is ConnectionState.Error -> Triple(SignalRed, SignalRedDim, "連線異常")
        ConnectionState.Disconnected -> Triple(TextMuted, SteelElevated, "未連線")
    }

    val subtitle = when {
        activePulseLabel != null -> activePulseLabel
        connectionState is ConnectionState.Connected && connectionState.isSimulated -> "離線演練中"
        connectionState is ConnectionState.Connected -> "烘豆機連線正常"
        connectionState is ConnectionState.Connecting -> "正在建立連線…"
        else -> "智慧烘焙控制系統"
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = CarbonVoid,
        border = BorderStroke(1.dp, SteelBorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Left: Brand title (fixed natural width so it is never obscured)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(ThermalAmberGlow)
                        .border(1.dp, ThermalAmber.copy(alpha = 0.7f), RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.LocalFireDepartment,
                        contentDescription = null,
                        tint = ThermalAmber,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.width(7.dp))
                Column {
                    Text(
                        text = "ROASTLINK",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.0.sp
                        ),
                        color = TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = if (activePulseLabel != null) ThermalAmber else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Center: Action feedback pill positioned between ROASTLINK and status chip
            var lastFeedback by remember { mutableStateOf<OperationFeedback?>(null) }
            LaunchedEffect(feedback) {
                if (feedback != null) lastFeedback = feedback
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = feedback != null,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(220))
                ) {
                    val fb = lastFeedback
                    if (fb != null) {
                        val (fbMsg, fbAccent) = when (fb) {
                            is OperationFeedback.Success -> fb.message to SignalGreen
                            is OperationFeedback.Warning -> fb.message to SignalYellow
                            is OperationFeedback.Failure -> fb.message to SignalRed
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = SteelElevated,
                            border = BorderStroke(1.dp, fbAccent.copy(alpha = 0.75f)),
                            modifier = Modifier.testTag("top_feedback_snackbar")
                        ) {
                            Text(
                                text = fbMsg,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Right: Connection status chip (fixed natural width so it is never obscured)
            Surface(
                onClick = onQuickAction,
                shape = RoundedCornerShape(20.dp),
                color = bgColor,
                border = BorderStroke(1.dp, dotColor.copy(alpha = 0.65f)),
                modifier = Modifier.testTag("header_status_chip")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = dotColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun AlertBanner(
    message: String,
    isCritical: Boolean = true,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "alarm_pulse")
    val pulseAlpha by infinite.animateFloat(
        initialValue = if (isCritical) 0.72f else 0.92f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(550),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alarm_alpha"
    )
    val accent = if (isCritical) SignalRed else SignalYellow
    val bg = if (isCritical) SignalRedDim else SignalYellowDim

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(pulseAlpha)
            .testTag("alert_banner"),
        color = bg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.5.dp, accent)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isCritical) Icons.Filled.ErrorOutline else Icons.Filled.WarningAmber,
                contentDescription = message,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.labelLarge,
                color = if (isCritical) TextPrimary else SignalYellow,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun LedFlagIndicator(
    label: String,
    active: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (active) activeColor.copy(alpha = 0.18f) else SteelElevated,
        label = "led_bg"
    )
    val border by animateColorAsState(
        targetValue = if (active) activeColor else SteelBorderSubtle,
        label = "led_border"
    )
    val dot by animateColorAsState(
        targetValue = if (active) activeColor else TextMuted.copy(alpha = 0.45f),
        label = "led_dot"
    )

    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dot)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                color = if (active) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun RoastCurveChart(
    samples: List<TelemetrySample>,
    events: Map<RoastEventType, RoastEvent>,
    modifier: Modifier = Modifier,
    chartHeightDp: Int = 210,
    compactMode: Boolean = false,
    fillChartHeight: Boolean = false,
    recipeSteps: List<RecipeStep>? = null
) {
    val textMeasurer = rememberTextMeasurer()
    val recipeRamps = recipeSteps?.let { RecipeCurveMath.buildRamps(it) }.orEmpty()
    val hasRecipeOverlay = recipeRamps.isNotEmpty()
    val recipeTotalSec = recipeRamps.lastOrNull()?.endSecond ?: 0

    IndustrialCard(
        modifier = modifier,
        containerColor = SteelSurface,
        contentPadding = PaddingValues(10.dp)
    ) {
        if (!compactMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (hasRecipeOverlay) "追曲線即時監控" else "即時烘焙曲線",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(if (hasRecipeOverlay) 10.dp else 7.dp)) {
                    LegendChip("豆溫", ThermalAmber)
                    if (hasRecipeOverlay) {
                        LegendChip("配方曲線", AirflowCyan)
                    } else {
                        LegendChip("目標", AirflowCyan)
                        LegendChip("風量", SignalGreen)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        val boxHeightMod = if (fillChartHeight) {
            Modifier.weight(1f).fillMaxWidth()
        } else {
            Modifier.fillMaxWidth().height(chartHeightDp.dp)
        }

        Box(
            modifier = boxHeightMod
                .clip(RoundedCornerShape(8.dp))
                .background(CarbonVoid)
                .border(1.dp, SteelBorderSubtle, RoundedCornerShape(8.dp))
        ) {
            if (samples.isEmpty() && !hasRecipeOverlay) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Filled.SensorsOff,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "等待烘焙曲線資料",
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "連線烘豆機或開啟示範模式即可即時繪圖",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            } else {
                val minTemp = 0f
                val maxSampleBt = samples.maxOfOrNull { it.btCelsius.toFloat() } ?: 0f
                val maxTemp = max(250f, maxSampleBt + 15f)
                val tempRange = (maxTemp - minTemp).coerceAtLeast(10f)
                val lastSampleSec = samples.lastOrNull()?.elapsedSeconds ?: 0
                val totalAxisSec = max(recipeTotalSec, lastSampleSec).coerceAtLeast(1).toFloat()

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 34.dp, end = 12.dp, top = 26.dp, bottom = 20.dp)
                ) {
                    val w = size.width
                    val h = size.height

                    fun yForTemp(temp: Float): Float {
                        val normalized = ((temp - minTemp) / tempRange).coerceIn(0f, 1f)
                        return h - (normalized * h)
                    }

                    fun xForSec(sec: Float): Float =
                        (sec / totalAxisSec).coerceIn(0f, 1f) * w

                    val count = samples.size
                    fun xForSample(idx: Int): Float {
                        return if (hasRecipeOverlay) {
                            xForSec(samples[idx].elapsedSeconds.toFloat())
                        } else {
                            if (count <= 1) w / 2f else (idx.toFloat() / (count - 1).toFloat()) * w
                        }
                    }

                    // Horizontal temperature grid lines
                    val gridTemps = listOf(0f, 50f, 100f, 150f, 200f, 250f)
                    gridTemps.forEach { t ->
                        if (t <= maxTemp) {
                            val y = yForTemp(t)
                            drawLine(
                                color = SteelBorderSubtle,
                                start = Offset(0f, y),
                                end = Offset(w, y),
                                strokeWidth = 1f
                            )
                        }
                    }

                    // Full recipe overlay (stepped airflow bars + full smooth target SV curve)
                    if (hasRecipeOverlay) {
                        recipeRamps.forEach { ramp ->
                            val sx = xForSec(ramp.startSecond.toFloat())
                            val ex = xForSec(ramp.endSecond.toFloat())
                            val segW = (ex - sx).coerceAtLeast(2f)
                            val airH = (ramp.endAir / 100f).coerceIn(0f, 1f) * (h * 0.42f)
                            drawRoundRect(
                                color = AirflowCyanGlow.copy(alpha = 0.28f),
                                topLeft = Offset(sx + 1f, h - airH),
                                size = Size((segW - 2f).coerceAtLeast(1f), airH),
                                cornerRadius = CornerRadius(3f, 3f)
                            )
                        }

                        val recipeApproach = Path()
                        val recipeRamp = Path()
                        recipeRamps.forEachIndexed { idx, ramp ->
                            val sx = xForSec(ramp.startSecond.toFloat())
                            val sy = yForTemp(ramp.startSv.toFloat())
                            val ex = xForSec(ramp.endSecond.toFloat())
                            val ey = yForTemp(ramp.endSv.toFloat())
                            if (idx == 0) {
                                recipeApproach.moveTo(sx, sy)
                                recipeApproach.lineTo(ex, ey)
                            } else {
                                if (idx == 1) recipeRamp.moveTo(sx, sy) else recipeRamp.lineTo(sx, sy)
                                recipeRamp.lineTo(ex, ey)
                            }
                        }
                        drawPath(
                            path = recipeApproach,
                            color = AirflowCyan.copy(alpha = 0.45f),
                            style = Stroke(
                                width = 2.4f,
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                            )
                        )
                        if (recipeRamps.size > 1) {
                            drawPath(
                                path = recipeRamp,
                                color = AirflowCyan.copy(alpha = 0.9f),
                                style = Stroke(
                                    width = 3.2f,
                                    cap = StrokeCap.Round,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 5f), 0f)
                                )
                            )
                        }
                        // Waypoint dots at each step's cumulative endSecond
                        recipeRamps.forEach { ramp ->
                            val ex = xForSec(ramp.endSecond.toFloat())
                            val ey = yForTemp(ramp.endSv.toFloat())
                            drawCircle(color = CarbonVoid, radius = 4.5f, center = Offset(ex, ey))
                            drawCircle(color = AirflowCyan, radius = 2.8f, center = Offset(ex, ey))
                        }
                    }

                    if (samples.isNotEmpty()) {
                        // In Manual mode & saved batch history (no full recipe overlay),
                        // show recorded airflow as a translucent green stepped area + live actual SV dashed cyan line
                        if (!hasRecipeOverlay) {
                            val airArea = Path()
                            val airLine = Path()
                            fun yForAir(air: Int): Float =
                                h - ((air / 100f).coerceIn(0f, 1f) * (h * 0.42f))
                            samples.forEachIndexed { idx, s ->
                                val x = xForSample(idx)
                                val y = yForAir(s.airflow)
                                if (idx == 0) {
                                    airArea.moveTo(x, h)
                                    airArea.lineTo(x, y)
                                    airLine.moveTo(x, y)
                                } else {
                                    val prevY = yForAir(samples[idx - 1].airflow)
                                    airArea.lineTo(x, prevY)
                                    airArea.lineTo(x, y)
                                    airLine.lineTo(x, prevY)
                                    airLine.lineTo(x, y)
                                }
                            }
                            airArea.lineTo(xForSample(count - 1), h)
                            airArea.close()
                            drawPath(
                                path = airArea,
                                color = SignalGreen.copy(alpha = 0.16f)
                            )
                            drawPath(
                                path = airLine,
                                color = SignalGreen.copy(alpha = 0.58f),
                                style = Stroke(width = 1.8f, cap = StrokeCap.Round)
                            )

                            val svPath = Path()
                            samples.forEachIndexed { idx, s ->
                                val x = xForSample(idx)
                                val y = yForTemp(s.actualSv.toFloat())
                                if (idx == 0) svPath.moveTo(x, y) else svPath.lineTo(x, y)
                            }
                            drawPath(
                                path = svPath,
                                color = AirflowCyan.copy(alpha = 0.8f),
                                style = Stroke(
                                    width = 3f,
                                    cap = StrokeCap.Round,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 5f), 0f)
                                )
                            )
                        }

                        // Live Bean Temp curve + amber glow fill
                        val btPath = Path()
                        val areaPath = Path()
                        samples.forEachIndexed { idx, s ->
                            val x = xForSample(idx)
                            val y = yForTemp(s.btCelsius.toFloat())
                            if (idx == 0) {
                                btPath.moveTo(x, y)
                                areaPath.moveTo(x, h)
                                areaPath.lineTo(x, y)
                            } else {
                                btPath.lineTo(x, y)
                                areaPath.lineTo(x, y)
                            }
                        }
                        val lastX = xForSample(count - 1)
                        areaPath.lineTo(lastX, h)
                        areaPath.close()

                        drawPath(
                            path = areaPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(ThermalAmber.copy(alpha = 0.28f), Color.Transparent),
                                startY = 0f,
                                endY = h
                            )
                        )
                        drawPath(
                            path = btPath,
                            color = ThermalAmber,
                            style = Stroke(width = 4.5f, cap = StrokeCap.Round)
                        )

                        // When chasing a recipe, show a subtle vertical tracking line at current elapsed time
                        if (hasRecipeOverlay) {
                            val curSec = samples.last().elapsedSeconds.toFloat()
                            val cx = xForSec(curSec)
                            drawLine(
                                color = SignalGreen.copy(alpha = 0.55f),
                                start = Offset(cx, 0f),
                                end = Offset(cx, h),
                                strokeWidth = 1.8f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
                            )
                        }

                        // Plot Roast Milestone Markers (轉黃 / 一爆 / 下豆)
                        val orderedEvents = listOf(
                            RoastEventType.YELLOWING,
                            RoastEventType.FIRST_CRACK,
                            RoastEventType.DROP
                        ).mapNotNull { events[it] }

                        orderedEvents.forEachIndexed { evOrder, ev ->
                            val mx = if (hasRecipeOverlay) {
                                xForSec(ev.elapsedSeconds.toFloat())
                            } else {
                                var closestIdx = 0
                                var bestDiff = Int.MAX_VALUE
                                samples.forEachIndexed { idx, s ->
                                    val d = abs(s.elapsedSeconds - ev.elapsedSeconds)
                                    if (d <= bestDiff) {
                                        bestDiff = d
                                        closestIdx = idx
                                    }
                                }
                                xForSample(closestIdx)
                            }
                            val my = yForTemp(ev.btCelsius.toFloat())
                            val evColor = colorForRoastEvent(ev.type)

                            drawLine(
                                color = evColor.copy(alpha = 0.78f),
                                start = Offset(mx, 0f),
                                end = Offset(mx, h),
                                strokeWidth = 2f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                            )
                            drawCircle(color = evColor.copy(alpha = 0.35f), radius = 12f, center = Offset(mx, my))
                            drawCircle(color = CarbonVoid, radius = 6.5f, center = Offset(mx, my))
                            drawCircle(color = evColor, radius = 4.5f, center = Offset(mx, my))

                            if (!compactMode) {
                                val tagText = "${ev.type.shortLabel} ${formatDuration(ev.elapsedSeconds)}"
                                val layout = textMeasurer.measure(
                                    text = tagText,
                                    style = TextStyle(
                                        color = CarbonVoid,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = JetBrainsMonoFamily
                                    )
                                )
                                val pillW = layout.size.width + 10f
                                val pillH = layout.size.height + 4f
                                val pillX = (mx - pillW / 2f).coerceIn(0f, (w - pillW).coerceAtLeast(0f))
                                val pillY = if (evOrder % 2 == 1) -pillH - 2f else -pillH - 2f
                                drawRoundRect(
                                    color = evColor,
                                    topLeft = Offset(pillX, pillY.coerceAtLeast(-24f)),
                                    size = Size(pillW, pillH),
                                    cornerRadius = CornerRadius(6f, 6f)
                                )
                                drawText(
                                    textLayoutResult = layout,
                                    topLeft = Offset(pillX + 5f, pillY.coerceAtLeast(-24f) + 2f)
                                )
                            }
                        }

                        // Live current BT point glow
                        val lastY = yForTemp(samples.last().btCelsius.toFloat())
                        drawCircle(color = ThermalAmber.copy(alpha = 0.38f), radius = 13f, center = Offset(lastX, lastY))
                        drawCircle(color = ThermalAmber, radius = 5.5f, center = Offset(lastX, lastY))
                    }
                }

                // Y-axis temperature labels overlay
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxSize()
                        .padding(start = 4.dp, top = 20.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("250", fontSize = 9.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                    Text("200", fontSize = 9.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                    Text("150", fontSize = 9.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                    Text("100", fontSize = 9.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                    Text("50", fontSize = 9.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                    Text("0", fontSize = 9.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                }

                // X-axis start/current/end labels
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 34.dp, end = 12.dp, bottom = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (hasRecipeOverlay) {
                        Text("00:00", fontSize = 9.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                        Text(
                            text = if (samples.isEmpty()) "待命 · 可追蹤全段配方" else "目前 ${formatDuration(lastSampleSec)}",
                            fontSize = 9.sp,
                            color = if (samples.isEmpty()) TextMuted else SignalGreen,
                            fontFamily = JetBrainsMonoFamily
                        )
                        val endSec = max(recipeTotalSec, lastSampleSec)
                        Text(
                            text = "${formatDuration(endSec)} (${endSec}s)",
                            fontSize = 9.sp,
                            color = TextSecondary,
                            fontFamily = JetBrainsMonoFamily
                        )
                    } else {
                        Text(
                            text = formatDuration(samples.first().elapsedSeconds),
                            fontSize = 9.sp,
                            color = TextMuted,
                            fontFamily = JetBrainsMonoFamily
                        )
                        Text(
                            text = "${samples.size} 筆取樣",
                            fontSize = 9.sp,
                            color = TextMuted,
                            fontFamily = JetBrainsMonoFamily
                        )
                        Text(
                            text = formatDuration(samples.last().elapsedSeconds),
                            fontSize = 9.sp,
                            color = TextSecondary,
                            fontFamily = JetBrainsMonoFamily
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RecipeProfileChart(
    steps: List<RecipeStep>,
    modifier: Modifier = Modifier,
    chartHeightDp: Int = 175,
    showRampBadges: Boolean = true,
    currentElapsedSeconds: Int? = null
) {
    val ramps = RecipeCurveMath.buildRamps(steps)
    val totalTime = ramps.lastOrNull()?.endSecond ?: 0
    val textMeasurer = rememberTextMeasurer()

    IndustrialCard(
        modifier = modifier,
        containerColor = SteelSurface,
        contentPadding = PaddingValues(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "平滑曲線預覽",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                if (ramps.isNotEmpty()) {
                    Text(
                        text = "溫度段間平滑內插 · 風量維持分段階梯",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = TextMuted
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LegendChip("目標溫 °C", ThermalAmber)
                LegendChip("風量 %", AirflowCyan)
            }
        }
        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeightDp.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(CarbonVoid)
                .border(1.dp, SteelBorderSubtle, RoundedCornerShape(8.dp))
        ) {
            if (ramps.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "輸入步驟時間與目標溫度即可預覽平滑曲線",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted
                    )
                }
            } else {
                val minTemp = 0f
                val maxTemp = 250f
                val safeTotal = totalTime.coerceAtLeast(1).toFloat()

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 32.dp, end = 14.dp, top = 20.dp, bottom = 22.dp)
                ) {
                    val w = size.width
                    val h = size.height

                    fun xForSec(sec: Float): Float = (sec / safeTotal).coerceIn(0f, 1f) * w
                    fun yForTemp(temp: Float): Float =
                        h - (((temp - minTemp) / (maxTemp - minTemp)).coerceIn(0f, 1f) * h)

                    // Horizontal temperature grid lines (0..250 in steps of 50)
                    listOf(0f, 50f, 100f, 150f, 200f, 250f).forEach { t ->
                        val y = yForTemp(t)
                        drawLine(
                            color = SteelBorderSubtle,
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = 1f
                        )
                    }

                    // Stepped Airflow bars per segment (NOT smoothed, matches original style)
                    ramps.forEach { ramp ->
                        val sx = xForSec(ramp.startSecond.toFloat())
                        val ex = xForSec(ramp.endSecond.toFloat())
                        val segW = (ex - sx).coerceAtLeast(2f)
                        val airH = (ramp.endAir / 100f).coerceIn(0f, 1f) * (h * 0.55f)
                        drawRoundRect(
                            color = AirflowCyanGlow,
                            topLeft = Offset(sx + 2f, h - airH),
                            size = Size((segW - 4f).coerceAtLeast(2f), airH),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                    }

                    // Smooth SV linear ramp curve + amber area fill
                    val approachPath = Path()
                    val rampPath = Path()
                    val svAreaPath = Path()
                    ramps.forEachIndexed { idx, ramp ->
                        val sx = xForSec(ramp.startSecond.toFloat())
                        val sy = yForTemp(ramp.startSv.toFloat())
                        val ex = xForSec(ramp.endSecond.toFloat())
                        val ey = yForTemp(ramp.endSv.toFloat())
                        if (idx == 0) {
                            approachPath.moveTo(sx, sy)
                            approachPath.lineTo(ex, ey)
                            svAreaPath.moveTo(sx, h)
                            svAreaPath.lineTo(sx, sy)
                            svAreaPath.lineTo(ex, ey)
                        } else {
                            if (idx == 1) {
                                rampPath.moveTo(sx, sy)
                            } else {
                                rampPath.lineTo(sx, sy)
                            }
                            rampPath.lineTo(ex, ey)
                            svAreaPath.lineTo(sx, sy)
                            svAreaPath.lineTo(ex, ey)
                        }
                    }
                    svAreaPath.lineTo(xForSec(ramps.last().endSecond.toFloat()), h)
                    svAreaPath.close()

                    drawPath(
                        path = svAreaPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(ThermalAmber.copy(alpha = 0.25f), Color.Transparent),
                            startY = 0f,
                            endY = h
                        )
                    )
                    // Subtle dashed approach from 0s to Step 1 dot (no dot at 0s!)
                    drawPath(
                        path = approachPath,
                        color = ThermalAmber.copy(alpha = 0.55f),
                        style = Stroke(
                            width = 3f,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                        )
                    )
                    // Solid smooth ramp connecting Step 1 dot -> Step 2 dot -> ...
                    if (ramps.size > 1) {
                        drawPath(
                            path = rampPath,
                            color = ThermalAmber,
                            style = Stroke(width = 4.5f, cap = StrokeCap.Round)
                        )
                    }

                    // Step transition guide lines and waypoint dots placed at EACH STEP'S CUMULATIVE endSecond
                    // (e.g., Step 1 = 100s is plotted at t = 100s, NOT at t = 0s!)
                    ramps.forEach { ramp ->
                        val ex = xForSec(ramp.endSecond.toFloat())
                        val ey = yForTemp(ramp.endSv.toFloat())
                        drawLine(
                            color = ThermalAmber.copy(alpha = 0.28f),
                            start = Offset(ex, 0f),
                            end = Offset(ex, h),
                            strokeWidth = 1f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
                        )
                        drawCircle(color = CarbonVoid, radius = 6f, center = Offset(ex, ey))
                        drawCircle(color = ThermalAmber, radius = 4f, center = Offset(ex, ey))

                        // Label the waypoint temperature and cumulative time above dot
                        val labelText = "${ramp.endSv}°"
                        val layout = textMeasurer.measure(
                            text = labelText,
                            style = TextStyle(
                                color = TextPrimary,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = JetBrainsMonoFamily
                            )
                        )
                        val lx = (ex - layout.size.width / 2f).coerceIn(0f, (w - layout.size.width).coerceAtLeast(0f))
                        val ly = (ey - layout.size.height - 5f).coerceAtLeast(-16f)
                        drawText(textLayoutResult = layout, topLeft = Offset(lx, ly))
                    }

                    // Optional live playback / scrubber vertical cursor
                    if (currentElapsedSeconds != null && totalTime > 0) {
                        val cursorPoint = RecipeCurveMath.interpolateAt(steps, currentElapsedSeconds)
                        if (cursorPoint != null) {
                            val cx = xForSec(cursorPoint.elapsedSeconds.toFloat())
                            val cy = yForTemp(cursorPoint.targetSv.toFloat())
                            drawLine(
                                color = SignalGreen,
                                start = Offset(cx, 0f),
                                end = Offset(cx, h),
                                strokeWidth = 2.5f
                            )
                            drawCircle(
                                color = SignalGreen.copy(alpha = 0.35f),
                                radius = 11f,
                                center = Offset(cx, cy)
                            )
                            drawCircle(
                                color = SignalGreen,
                                radius = 5f,
                                center = Offset(cx, cy)
                            )
                        }
                    }
                }

                // Y-axis labels
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxSize()
                        .padding(start = 4.dp, top = 14.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("250", fontSize = 8.5.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                    Text("200", fontSize = 8.5.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                    Text("150", fontSize = 8.5.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                    Text("100", fontSize = 8.5.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                    Text("50", fontSize = 8.5.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                    Text("0", fontSize = 8.5.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                }

                // X-axis time labels
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 32.dp, end = 14.dp, bottom = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("00:00", fontSize = 8.5.sp, color = TextMuted, fontFamily = JetBrainsMonoFamily)
                    if (totalTime > 0) {
                        val firstAnchor = ramps.first()
                        val midText = if (ramps.size > 1 && firstAnchor.endSecond in 1 until totalTime) {
                            "第1點 ${firstAnchor.endSecond}s"
                        } else {
                            formatDuration(totalTime / 2)
                        }
                        Text(
                            midText,
                            fontSize = 8.5.sp,
                            color = TextMuted,
                            fontFamily = JetBrainsMonoFamily
                        )
                        Text(
                            "${formatDuration(totalTime)} (${totalTime}s)",
                            fontSize = 8.5.sp,
                            color = TextSecondary,
                            fontFamily = JetBrainsMonoFamily
                        )
                    }
                }
            }
        }

        // Scrollable segment slope badges (e.g., "第1點 100s", "1→2 +0.60°C/秒")
        if (showRampBadges && ramps.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ramps.forEach { ramp ->
                    val segLabel = if (ramp.fromStepNumber != null) {
                        "${ramp.fromStepNumber}→${ramp.toStepNumber}"
                    } else {
                        "第${ramp.toStepNumber}段(${ramp.endSecond}s)"
                    }
                    val badgeValue = if (ramp.fromStepNumber == null) {
                        "${ramp.endSv}°C"
                    } else {
                        RecipeCurveMath.formatRatePerSecond(ramp.ratePerSecond)
                    }
                    val rateColor = when {
                        ramp.fromStepNumber == null -> TextPrimary
                        ramp.ratePerSecond > 0.0 -> ThermalAmber
                        ramp.ratePerSecond < 0.0 -> AirflowCyan
                        else -> TextSecondary
                    }
                    Surface(
                        color = CarbonVoid,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, SteelBorderSubtle)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = segLabel,
                                fontSize = 10.sp,
                                color = TextMuted,
                                fontFamily = JetBrainsMonoFamily
                            )
                            Text(
                                text = badgeValue,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = rateColor,
                                fontFamily = JetBrainsMonoFamily
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendChip(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = TextSecondary
        )
    }
}
