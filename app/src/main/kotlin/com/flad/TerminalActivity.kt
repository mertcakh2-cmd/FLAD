package com.flad

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class TerminalActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            TerminalScreen()
        }
    }
}

@Composable
fun TerminalScreen() {

    var command by remember { mutableStateOf("") }

    var output by remember {
        mutableStateOf(
            "FLAD Terminal\n" +
            "Ubuntu rootfs is not connected yet.\n\n" +
            "This is currently a terminal UI preview.\n"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101014))
            .padding(16.dp)
    ) {

        Text(
            "FLAD TERMINAL",
            color = Color(0xFFE95420),
            fontSize = 18.sp
        )

        Spacer(Modifier.height(16.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(
                    Color(0xFF191920),
                    RoundedCornerShape(14.dp)
                )
                .padding(14.dp)
        ) {
            Text(
                output,
                color = Color(0xFFDDDDDD),
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(12.dp))

        Row {
            Text(
                "flad@ubuntu:~$ ",
                color = Color(0xFFE95420),
                fontFamily = FontFamily.Monospace
            )

            BasicTextField(
                value = command,
                onValueChange = { command = it },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(
                    color = Color.White,
                    fontFamily = FontFamily.Monospace
                ),
                modifier = Modifier.weight(1f)
            )
        }

        Button(
            onClick = {
                output += "\n$command\n"
                output += "Ubuntu execution is not connected yet.\n"
                command = ""
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Execute")
        }
    }
}
