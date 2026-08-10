package dev.livora.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.livora.core.probe.DeviceProfile
import dev.livora.core.probe.DeviceTier
import dev.livora.ui.theme.AccentBlue
import dev.livora.ui.theme.BackgroundCard
import dev.livora.ui.theme.BackgroundElevated
import dev.livora.ui.theme.LiveRed
import dev.livora.ui.theme.StatusGreen
import dev.livora.ui.theme.StatusOrange
import dev.livora.ui.theme.SurfaceStroke
import dev.livora.ui.theme.TextPrimary
import dev.livora.ui.theme.TextSecondary

/**
 * Home screen — shown after a successful Phase 0 probe.
 *
 * Displays the validated device capabilities and the tier assignment.
 * The "Go Live" button is the Phase 1 entry point — it will start the
 * [StreamingForegroundService] and open the stream configuration flow.
 *
 * No hardcoded capability values — everything displayed is pulled from [DeviceProfile].
 */
@Composable
fun HomeScreen(deviceProfile: DeviceProfile) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp)
    ) {
        // Header
        Text(
            text = "Livora",
            style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Bold)
        )
        Text(
            text = "Vertical streaming, pro grade.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )

        Spacer(modifier = Modifier.height(32.dp))

        // Device tier card
        TierCard(deviceProfile)

        Spacer(modifier = Modifier.height(16.dp))

        // Capability details
        CapabilityGrid(deviceProfile)

        Spacer(modifier = Modifier.height(32.dp))

        // Go Live button
        Button(
            onClick = { /* TODO Phase 1: launch stream config screen */ },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = LiveRed)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(TextPrimary, shape = RoundedCornerShape(4.dp))
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "Go Live",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = TextPrimary
                )
            )
        }
    }
}

@Composable
private fun TierCard(profile: DeviceProfile) {
    val (tierLabel, tierColor, tierDescription) = when (profile.tier) {
        DeviceTier.FLAGSHIP -> Triple(
            "Flagship",
            StatusGreen,
            "1080p encoding available. All presets unlocked."
        )
        DeviceTier.MID -> Triple(
            "Mid-range",
            StatusOrange,
            "720p optimized. 1080p not recommended on this device."
        )
        DeviceTier.LOW -> Triple(
            "Entry-level",
            LiveRed,
            "480p stable. Higher resolutions exceed hardware limits."
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BackgroundCard)
            .border(1.dp, SurfaceStroke, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Speed,
            contentDescription = null,
            tint = tierColor,
            modifier = Modifier.size(28.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = tierLabel,
                style = MaterialTheme.typography.titleMedium.copy(
                    color = tierColor,
                    fontWeight = FontWeight.SemiBold
                )
            )
            Text(
                text = tierDescription,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun CapabilityGrid(profile: DeviceProfile) {
    val thermalText = if (profile.thermalHeadroomAfterBenchmark < 0f)
        "N/A"
    else
        "%.0f%%".format(profile.thermalHeadroomAfterBenchmark * 100)

    val bitrateKbps = profile.maxValidatedBitrateBps / 1000

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CapabilityTile(
                icon = Icons.Outlined.Videocam,
                label = "Max Resolution",
                value = "${profile.maxValidatedWidth}x${profile.maxValidatedHeight}",
                modifier = Modifier.weight(1f)
            )
            CapabilityTile(
                icon = Icons.Outlined.Speed,
                label = "Max Bitrate",
                value = "${bitrateKbps} kbps",
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CapabilityTile(
                icon = Icons.Outlined.Videocam,
                label = "60fps Support",
                value = if (profile.supports60fps) "Yes" else "No",
                valueColor = if (profile.supports60fps) StatusGreen else TextSecondary,
                modifier = Modifier.weight(1f)
            )
            CapabilityTile(
                icon = Icons.Outlined.Thermostat,
                label = "Thermal Headroom",
                value = thermalText,
                modifier = Modifier.weight(1f)
            )
        }
        CapabilityTile(
            icon = Icons.Outlined.Memory,
            label = "Encoder",
            value = profile.encoderName,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun CapabilityTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = TextPrimary,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(BackgroundElevated)
            .border(1.dp, SurfaceStroke, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = AccentBlue,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold,
                color = valueColor
            )
        )
    }
}
