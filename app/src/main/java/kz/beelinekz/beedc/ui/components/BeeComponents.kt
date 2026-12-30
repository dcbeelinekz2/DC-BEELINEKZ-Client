package kz.beelinekz.beedc.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kz.beelinekz.beedc.R
import kz.beelinekz.beedc.protocol.HubConnectionState
import kz.beelinekz.beedc.protocol.HubProtocol
import kz.beelinekz.beedc.protocol.HubSessionSummary
import kz.beelinekz.beedc.ui.theme.LocalBeeColors

/**
 * Signature dcbeelinekz-style diagonal gold/obsidian hazard ribbon.
 */
@Composable
fun BeeStripeRibbon(
    modifier: Modifier = Modifier,
    height: Dp = 5.dp
) {
    val beeColors = LocalBeeColors.current
    val stripeA = beeColors.stripeGold
    val stripeB = beeColors.stripeDark

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(2.dp))
    ) {
        drawRect(color = stripeB)
        val stripeWidth = size.height * 2.2f
        val step = stripeWidth * 2f
        var x = -size.height
        while (x < size.width + size.height) {
            val path = Path().apply {
                moveTo(x, size.height)
                lineTo(x + stripeWidth, size.height)
                lineTo(x + stripeWidth + size.height, 0f)
                lineTo(x + size.height, 0f)
                close()
            }
            drawPath(path, color = stripeA)
            x += step
        }
    }
}

@Composable
fun MultiHubTabStrip(
    sessions: List<HubSessionSummary>,
    activeSessionKey: String?,
    onSelect: (String) -> Unit,
    onClose: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (sessions.isEmpty()) return
    val beeColors = LocalBeeColors.current

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(sessions, key = { it.sessionKey }) { session ->
            val selected = session.sessionKey == activeSessionKey
            val dotColor = when (session.state) {
                is HubConnectionState.Connected -> beeColors.online
                is HubConnectionState.Connecting -> MaterialTheme.colorScheme.primary
                is HubConnectionState.Error -> MaterialTheme.colorScheme.error
                HubConnectionState.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .height(48.dp)
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(session.sessionKey) }
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    if (session.protocol.isTls()) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "TLS",
                            tint = beeColors.online,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = session.title.take(18),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (session.unreadPmCount > 0) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = session.unreadPmCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                    IconButton(onClick = { onClose(session.sessionKey) }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Закрыть вкладку хаба",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ConnectionStatusBadge(
    state: HubConnectionState,
    modifier: Modifier = Modifier
) {
    val beeColors = LocalBeeColors.current
    val (dotColor, bgColor, textColor, label) = when (state) {
        is HubConnectionState.Connected -> Quad(
            beeColors.online,
            beeColors.online.copy(alpha = 0.14f),
            beeColors.online,
            "ОНЛАЙН"
        )
        is HubConnectionState.Connecting -> Quad(
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
            MaterialTheme.colorScheme.primary,
            state.stage.uppercase()
        )
        is HubConnectionState.Error -> Quad(
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            "ОШИБКА"
        )
        HubConnectionState.Disconnected -> Quad(
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "ОФФЛАЙН"
        )
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bgColor)
            .border(1.dp, dotColor.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ActiveHubStrip(
    state: HubConnectionState,
    userCount: Int,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val beeColors = LocalBeeColors.current
    val borderBrush = when (state) {
        is HubConnectionState.Connected -> Brush.horizontalGradient(
            listOf(beeColors.online.copy(alpha = 0.45f), MaterialTheme.colorScheme.outline)
        )
        is HubConnectionState.Connecting -> Brush.horizontalGradient(
            listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), MaterialTheme.colorScheme.outline)
        )
        else -> Brush.horizontalGradient(
            listOf(MaterialTheme.colorScheme.outline, MaterialTheme.colorScheme.outline)
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, borderBrush, MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ConnectionStatusBadge(state = state)
                    if (state is HubConnectionState.Connected) {
                        Text(
                            text = "${state.address.protocol.label} • $userCount юз.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                val subtitle = when (state) {
                    is HubConnectionState.Connected -> "${state.hubName} • ${state.address.display}"
                    is HubConnectionState.Connecting -> "Соединение с ${state.address.display}…"
                    is HubConnectionState.Error -> state.message
                    HubConnectionState.Disconnected -> "Нет активного подключения к хабу"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (state is HubConnectionState.Connected || state is HubConnectionState.Connecting) {
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = onActionClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.minimumInteractiveComponentSize().height(48.dp)
                ) {
                    Text(text = "Стоп", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun NetworkEmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(132.dp)
                .clip(RoundedCornerShape(24.dp))
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                    RoundedCornerShape(24.dp)
                )
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_network_empty_1798041850628),
                contentDescription = stringResource(R.string.cd_empty_network),
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Text(text = actionLabel)
            }
        }
    }
}

@Composable
fun BeeHexDot(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 10.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val r = this.size.minDimension / 2f
        val path = Path().apply {
            for (i in 0..5) {
                val angle = Math.toRadians((60 * i - 30).toDouble())
                val px = cx + (r * kotlin.math.cos(angle)).toFloat()
                val py = cy + (r * kotlin.math.sin(angle)).toFloat()
                if (i == 0) moveTo(px, py) else lineTo(px, py)
            }
            close()
        }
        drawPath(path, color = color)
        drawLine(
            color = color.copy(alpha = 0.6f),
            start = Offset(cx - r * 0.3f, cy),
            end = Offset(cx + r * 0.3f, cy),
            strokeWidth = 1f,
            cap = StrokeCap.Round
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
