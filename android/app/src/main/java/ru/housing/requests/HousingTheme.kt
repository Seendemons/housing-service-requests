package ru.housing.requests

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val colors = lightColorScheme(
    primary = Color(0xFF3159D9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEAF1FF),
    onPrimaryContainer = Color(0xFF234FC2),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF17243F),
    surface = Color.White,
    surfaceContainerHigh = Color.White,
    onSurface = Color(0xFF17243F),
    onSurfaceVariant = Color(0xFF586881),
    outline = Color(0xFFBFCDE2),
    outlineVariant = Color(0xFFE1E6EF),
    error = Color(0xFFAE3040),
)

@Composable
internal fun HousingTheme(content: @Composable () -> Unit) {
    val type = MaterialTheme.typography
    MaterialTheme(
        colorScheme = colors,
        typography = Typography(
            headlineMedium = type.headlineMedium.copy(
                fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp,
            ),
            titleLarge = type.titleLarge.copy(
                fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp,
            ),
            labelLarge = type.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            bodyLarge = type.bodyLarge.copy(letterSpacing = 0.sp, lineHeight = 23.sp),
        ),
        shapes = Shapes(large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp)),
        content = content,
    )
}

@Composable
internal fun Header(login: String? = null, logout: (() -> Unit)? = null) {
    Surface {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Image(painterResource(R.drawable.ic_house), null, Modifier.size(38.dp))
                if (login == null) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(vertical = 10.dp))
                } else {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.account_login, login), fontWeight = FontWeight.SemiBold)
                        Caption(stringResource(R.string.account_role))
                    }
                }
                if (logout != null) {
                    OutlinedButton(logout, shape = MaterialTheme.shapes.medium,
                        contentPadding = PaddingValues(horizontal = 16.dp)) {
                        Text(stringResource(R.string.logout), color = colors.onSurface)
                    }
                }
            }
            HorizontalDivider()
        }
    }
}

@Composable
internal fun Skyline(compact: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(listOf(Color(0xFFEDF3FF), Color(0xFFD9E8FF)))),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
        Image(
            painterResource(R.drawable.quarter), contentDescription = null,
            modifier = Modifier.align(Alignment.End).fillMaxWidth(if (compact) 0.52f else 0.86f),
        )
    }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

@Composable
internal fun Status(status: RequestStatus) {
    val (ink, tint) = when (status) {
        RequestStatus.Draft -> Color(0xFF525E76) to Color(0xFFEEF1F6)
        RequestStatus.New -> colors.onPrimaryContainer to colors.primaryContainer
        RequestStatus.InProgress -> Color(0xFF904D09) to Color(0xFFFFF2D9)
        RequestStatus.Closed -> Color(0xFF067052) to Color(0xFFDEF7ED)
    }
    Surface(shape = CircleShape, color = tint, contentColor = ink) {
        Row(Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(7.dp).background(ink, CircleShape))
            Text(stringResource(status.label), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun Caption(value: String) {
    Text(value, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
}

@Composable
internal fun Title(value: String) {
    Text(value, style = MaterialTheme.typography.headlineMedium)
}
