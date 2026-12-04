package com.flad

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val Background = Color(0xFF111116)
private val SurfaceDark = Color(0xFF1D1D26)
private val UbuntuOrange = Color(0xFFE95420)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = UbuntuOrange,
                    background = Background,
                    surface = SurfaceDark
                )
            ) {
                FLADScreen(
                    onOpenTerminal = {
                        startActivity(
                            Intent(
                                this,
                                TerminalActivity::class.java
                            )
                        )
                    }
                )
            }
        }
    }
}

@Composable
fun FLADScreen(
    onOpenTerminal: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()

    var status by remember {
        mutableStateOf("Ubuntu is not installed")
    }

    var installing by remember {
        mutableStateOf(false)
    }

    var progress by remember {
        mutableFloatStateOf(0f)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {

            Spacer(Modifier.height(12.dp))

            Text(
                text = "FLAD",
                fontSize = 34.sp,
                color = UbuntuOrange,
                style = MaterialTheme.typography.headlineLarge
            )

            Text(
                text = "Terminal for Android",
                color = Color.LightGray,
                fontSize = 15.sp
            )

            Spacer(Modifier.height(12.dp))

            // Ubuntu installation card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = SurfaceDark
                ),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {

                    Text(
                        text = "Ubuntu LTS",
                        fontSize = 23.sp,
                        color = Color.White
                    )

                    Text(
                        text = status,
                        color = Color.LightGray
                    )

                    AnimatedVisibility(visible = installing) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = UbuntuOrange
                        )
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                installing = true
                                progress = 0f

                                try {
                                    UbuntuInstaller.download(
                                        context = context,
                                        progress = { value ->
                                            progress = value
                                        },
                                        status = { message ->
                                            status = message
                                        }
                                    )
                                } catch (e: Exception) {
                                    status = "Error: ${e.message}"
                                } finally {
                                    installing = false
                                }
                            }
                        },
                        enabled = !installing,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(50.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = UbuntuOrange
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null
                        )

                        Spacer(Modifier.width(8.dp))

                        Text("Download Ubuntu")
                    }
                }
            }

            // Terminal card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = SurfaceDark
                ),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {

                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = null,
                        tint = UbuntuOrange
                    )

                    Text(
                        text = "Terminal",
                        fontSize = 22.sp,
                        color = Color.White
                    )

                    Text(
                        text = "Open the FLAD terminal interface.",
                        color = Color.LightGray
                    )

                    Button(
                        onClick = onOpenTerminal,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(50.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = UbuntuOrange
                        )
                    ) {
                        Text("Open terminal")
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            Text(
                text = "FLAD • Ubuntu LTS",
                color = Color.Gray,
                fontSize = 12.sp,
                modifier = Modifier.align(
                    Alignment.CenterHorizontally
                )
            )
        }
    }
}
