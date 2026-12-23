package local.salt.netease.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import local.salt.netease.ui.data.PreviewBridgeRepository

@Preview(showBackground = true)
@Composable
private fun BridgeAppPreview() {
    BridgeApp(PreviewBridgeRepository(), darkTheme = false)
}
