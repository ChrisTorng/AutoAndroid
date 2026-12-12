package li.gkd.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
actual fun PrivilegeServicePage() {
    val mainVm = MainViewModel.requireCurrent()
    Column(Modifier.padding(24.dp)) {
        TextButton(onClick = { mainVm.navigator.pop() }) { Text("Back") }
        Text("AutoAndroid uses standard Android accessibility only. Privileged services are unavailable.")
    }
}
