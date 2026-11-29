package net.jejer.hipda.ui.designsystem

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import net.jejer.hipda.R
import net.jejer.hipda.ui.shell.ShellHingeBoundsDp
import net.jejer.hipda.ui.shell.calculateShellPaneLayout

@Composable
internal fun HingeReadoutScreen(onBack: () -> Unit) {
    val contextIsActivity = LocalContext.current is Activity
    val activity = LocalActivity.current
    val rawLayoutFlow = remember(activity) {
        activity?.let { WindowInfoTracker.getOrCreate(it).windowLayoutInfo(it) }
    }
    val rawFeatures = rawLayoutFlow?.collectAsState(initial = null)?.value
        ?.displayFeatures?.filterIsInstance<FoldingFeature>()
    val hinges = currentWindowAdaptiveInfoV2().windowPosture.hingeList
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerDpSize
    val separatingHinge = hinges.firstOrNull { it.isVertical && it.isSeparating }
    val hingeBoundsDp = separatingHinge?.bounds?.let { bounds ->
        with(density) { ShellHingeBoundsDp(bounds.left.toDp().value, bounds.right.toDp().value) }
    }
    val layoutMode = calculateShellPaneLayout(
        widthDp = window.width.value,
        heightDp = window.height.value,
        hingeBoundsDp = hingeBoundsDp,
        hasDetailContent = true,
    ).layoutMode
    val none = stringResource(R.string.preview_hinge_none)

    BackHandler(onBack = onBack)
    Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.common_action_back)) }
            Text(stringResource(R.string.preview_hinge_readout), style = MaterialTheme.typography.headlineSmall)
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Window: ${window.width.value} × ${window.height.value} dp\nlayoutMode: $layoutMode")
                    Text("Context is Activity: $contextIsActivity")

                    Text("WindowInfoTracker · FoldingFeature", style = MaterialTheme.typography.titleSmall)
                    when {
                        activity == null -> Text("LocalActivity: null")
                        rawFeatures == null -> Text("…")
                        rawFeatures.isEmpty() -> Text(none)
                        else -> rawFeatures.forEach { feature ->
                            Text(
                                "state: ${feature.state}\norientation: ${feature.orientation}\n" +
                                    "isSeparating: ${feature.isSeparating}\nocclusionType: ${feature.occlusionType}\n" +
                                    "bounds: ${feature.bounds.toShortString()} px",
                            )
                        }
                    }

                    Text("WindowPosture · hingeList", style = MaterialTheme.typography.titleSmall)
                    if (hinges.isEmpty()) Text(none)
                    hinges.forEach { hinge ->
                        val bounds = hinge.bounds
                        val boundsDp = with(density) {
                            listOf(bounds.left, bounds.top, bounds.right, bounds.bottom)
                                .joinToString(prefix = "[", postfix = "]") { it.toDp().value.toString() }
                        }
                        Text(
                            "isVertical: ${hinge.isVertical}\nisSeparating: ${hinge.isSeparating}\n" +
                                "isFlat: ${hinge.isFlat}\nisOccluding: ${hinge.isOccluding}\n" +
                                "bounds: [${bounds.left}, ${bounds.top}, ${bounds.right}, ${bounds.bottom}] px\n" +
                                "bounds: $boundsDp dp",
                        )
                    }
                }
            }
        }
    }
}
