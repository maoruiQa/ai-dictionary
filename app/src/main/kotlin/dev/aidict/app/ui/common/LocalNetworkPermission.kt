package dev.aidict.app.ui.common

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.aidict.model.LocalAddress

/** Android 17（API 37）起，targetSdk 37 的应用访问局域网地址必须先获得「附近的设备 / 本地网络」授权。 */
object LocalNetworkPermission {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    private const val API_LEVEL = 37

    fun needed(ctx: Context, urls: List<String>): Boolean =
        Build.VERSION.SDK_INT >= API_LEVEL && urls.any(LocalAddress::isLanUrl) &&
            ContextCompat.checkSelfPermission(ctx, PERMISSION) != PackageManager.PERMISSION_GRANTED
}

/**
 * 返回 request(urls, then)：这些地址里有局域网地址且尚未授权时先弹出系统授权框，结束后（无论允许与否）调用 then；
 * 不需要授权时直接调用 then。
 */
@Composable
fun rememberLocalNetworkRequest(): (List<String>, () -> Unit) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.invoke(); pending = null
    }
    return { urls, then ->
        if (LocalNetworkPermission.needed(ctx, urls)) {
            pending = then
            launcher.launch(LocalNetworkPermission.PERMISSION)
        } else then()
    }
}
