package com.flad

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

private val Lime = Color(0xFFC6FF00)
private val LimeDark = Color(0xFF91C900)
private val Background = Color(0xFF10120D)
private val SurfaceDark = Color(0xFF1C2017)
private val SurfaceLight = Color(0xFF292E22)
private val TextMuted = Color(0xFFAEB5A1)
private val Success = Color(0xFFB7F397)

@Composable
fun FLADTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Lime,
            onPrimary = Color(0xFF202600),
            primaryContainer = Color(0xFF354900),
            onPrimaryContainer = Color(0xFFE0FF9C),
            secondary = LimeDark,
            background = Background,
            surface = SurfaceDark,
            surfaceVariant = SurfaceLight,
            onBackground = Color.White,
            onSurface = Color.White,
            onSurfaceVariant = TextMuted
        ),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(28.dp),
            extraLarge = RoundedCornerShape(36.dp)
        ),
        content = content
    )
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            FLADTheme {
                FLADScreen(
                    onOpenTerminal = {
                        startActivity(
                            Intent(this, TerminalActivity::class.java)
                        )
                    }
                )
            }
        }
    }
}

@Composable
fun WavyProgressBar(
    progress: Float,
    indeterminate: Boolean,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "wave")

    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = 1800,
                easing = LinearEasing
            )
        ),
        label = "wavePhase"
    )

    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(500, easing = FastOutSlowInEasing),
        label = "progress"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
    ) {
        val width = size.width
        val centerY = size.height / 2f

        val amplitude = 5.dp.toPx()
        val wavelength = 34.dp.toPx()
        val stroke = 5.dp.toPx()

        fun createWave(endX: Float): Path {
            return Path().apply {
                var x = 0f

                while (x <= endX) {
                    val y = centerY +
                        sin(
                            (x / wavelength * 2f * PI + phase).toFloat()
                        ) * amplitude

                    if (x == 0f) {
                        moveTo(x, y)
                    } else {
                        lineTo(x, y)
                    }

                    x += 2f
                }

                val finalY = centerY +
                    sin(
                        (endX / wavelength * 2f * PI + phase).toFloat()
                    ) * amplitude

                lineTo(endX, finalY)
            }
        }

        // Track
        drawPath(
            path = createWave(width),
            color = SurfaceLight,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke,
                cap = StrokeCap.Round
            )
        )

        // Active wave
        val activeWidth = if (indeterminate) {
            width
        } else {
            width * animatedProgress
        }

        drawPath(
            path = createWave(activeWidth),
            color = Lime,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke,
                cap = StrokeCap.Round
            )
        )
    }
}

@Composable
fun FLADScreen(
    onOpenTerminal: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()

    var installed by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var extracting by remember { mutableStateOf(false) }

    var progress by remember { mutableFloatStateOf(0f) }

    var status by remember {
        mutableStateOf("Checking Ubuntu installation...")
    }

    LaunchedEffect(Unit) {
        installed = UbuntuInstaller.isInstalled(context)

        status = if (installed) {
            "Your Linux environment is ready."
        } else {
            "Ubuntu is waiting to be installed."
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Background
    ) {
        BoxWithConstraints {
            val tablet = maxWidth >= 700.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        horizontal = if (tablet) 40.dp else 22.dp,
                        vertical = 28.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {

                // HEADER

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            "FLAD",
                            color = Lime,
                            fontSize = 40.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-1).sp
                        )

                        Text(
                            "Linux, without limits.",
                            color = TextMuted,
                            fontSize = 14.sp
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(SurfaceLight),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Terminal,
                            contentDescription = null,
                            tint = Lime,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // INSTALLATION CARD

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(
                        containerColor = SurfaceDark
                    ),
                    elevation = CardDefaults.cardElevation(
                        defaultElevation = 0.dp
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    "LINUX ENVIRONMENT",
                                    color = Lime,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.5.sp
                                )

                                Spacer(Modifier.height(5.dp))

                                Text(
                                    "Ubuntu 24.04",
                                    color = Color.White,
                                    fontSize = 27.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            StatusBadge(installed)
                        }

                        HorizontalDivider(
                            color = Color.White.copy(alpha = 0.08f)
                        )

                        Text(
                            status,
                            color = TextMuted,
                            fontSize = 14.sp
                        )

                        if (installing) {
                            WavyProgressBar(
                                progress = progress,
                                indeterminate = extracting
                            )

                            Text(
                                if (extracting) {
                                    "Unpacking Linux filesystem..."
                                } else {
                                    "Downloading ${(progress / 0.45f * 100f)
                                        .toInt().coerceIn(0, 100)}%"
                                },
                                color = Lime,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    installing = true
                                    progress = 0f
                                    extracting = false

                                    try {
                                        UbuntuInstaller.install(
                                            context = context,
                                            progress = { progress = it },
                                            status = { status = it },
                                            extracting = { extracting = it }
                                        )

                                        installed =
                                            UbuntuInstaller.isInstalled(context)

                                    } catch (e: Exception) {
                                        status = "Installation failed: ${e.message}"
                                        installed = false
                                    } finally {
                                        installing = false
                                        extracting = false
                                    }
                                }
                            },
                            enabled = !installing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp),
                            shape = MaterialTheme.shapes.large,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Lime,
                                contentColor = Color(0xFF202600),
                                disabledContainerColor = Lime.copy(alpha = 0.3f)
                            )
                        ) {
                            Icon(
                                Icons.Default.Download,
                                contentDescription = null
                            )

                            Spacer(Modifier.width(10.dp))

                            Text(
                                when {
                                    installing -> "Installing..."
                                    installed -> "Reinstall Ubuntu"
                                    else -> "Install Ubuntu"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // TERMINAL CARD

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(
                        containerColor = SurfaceDark
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .background(
                                        Lime.copy(alpha = 0.12f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Terminal,
                                    contentDescription = null,
                                    tint = Lime
                                )
                            }

                            Spacer(Modifier.width(14.dp))

                            Column {
                                Text(
                                    "Terminal",
                                    color = Color.White,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold
                                )

                                Text(
                                    "Your Linux command line",
                                    color = TextMuted,
                                    fontSize = 13.sp
                                )
                            }
                        }

                        Button(
                            onClick = onOpenTerminal,
                            enabled = installed && !installing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp),
                            shape = MaterialTheme.shapes.large,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Lime,
                                contentColor = Color(0xFF202600),
                                disabledContainerColor = SurfaceLight,
                                disabledContentColor = TextMuted
                            )
                        ) {
                            Icon(
                                Icons.Default.Terminal,
                                contentDescription = null
                            )

                            Spacer(Modifier.width(10.dp))

                            Text(
                                "Open Ubuntu terminal",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // FOOTER

                Spacer(Modifier.height(12.dp))

                Text(
                    "FLAD  •  ARM64  •  UBUNTU LTS",
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    color = TextMuted,
                    fontSize = 11.sp,
                    letterSpacing = 1.2.sp
                )

                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun StatusBadge(installed: Boolean) {
    val color by animateColorAsState(
        targetValue = if (installed) Success else Lime,
        label = "statusColor"
    )

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            if (installed) Icons.Default.CheckCircle
            else Icons.Default.Download,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(14.dp)
        )

        Text(
            if (installed) "READY" else "NOT INSTALLED",
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
