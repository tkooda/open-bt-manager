package com.ionecho.openbtmanager.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

private val GreenLight = Color(0xFF2E7D32)
private val GreenDark = Color(0xFF81C784)
private val AmberLight = Color(0xFF9A6700)
private val AmberDark = Color(0xFFFFCA28)

@Composable
private fun isDark() = MaterialTheme.colorScheme.background.luminance() < 0.5f

@Composable
fun successColor(): Color = if (isDark()) GreenDark else GreenLight

@Composable
fun warningColor(): Color = if (isDark()) AmberDark else AmberLight
