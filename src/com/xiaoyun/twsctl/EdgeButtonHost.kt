package com.xiaoyun.twsctl

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text

/**
 * 官方 Wear OS Material 3 EdgeButton（androidx.wear.compose.material3.EdgeButton）。
 *
 * 外观（圆角胶囊、底部贴弧、文字/图标、按压涟漪）全部由官方组件绘制。
 * 布局固定 52dp（46dp 按钮 + 上下各 3dp 内边距），启动后即完成首次组合并预热硬件图层；
 * 弹出/收起只对整块 ComposeView 做 translationY 属性动画，不触发布局、重组与重绘，
 * 避免低功耗手表在逐帧改变 EdgeButton 高度时卡顿。
 */
class EdgeButtonHost @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AbstractComposeView(context, attrs, defStyleAttr) {

    private val colorScheme = ColorScheme(primary = Accent, onPrimary = OnAccent)
    private var clickListener: Runnable? = null
    private var shown = false

    init {
        // 把静态的官方按钮缓存成硬件图层，之后动画只是纹理位移
        setLayerType(LAYER_TYPE_HARDWARE, null)
        // 初始完全移出屏幕底部（父容器会裁剪），保持 VISIBLE 让 Compose 预先完成组合
        translationY = dp(52f)
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    fun setShown(show: Boolean) {
        if (show == shown) return
        shown = show
        animate().cancel()
        animate()
            .translationY(if (show) 0f else dp(52f))
            .setDuration(if (show) 200L else 150L)
            .setInterpolator(DecelerateInterpolator(1.8f))
            .start()
    }

    fun setEdgeClickListener(listener: Runnable) {
        clickListener = listener
    }

    @Composable
    override fun Content() {
        MaterialTheme(colorScheme = colorScheme) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.BottomCenter
            ) {
                EdgeButton(
                    onClick = { clickListener?.run() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxSize(),
                    buttonSize = EdgeButtonSize.ExtraSmall,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = OnAccent
                    )
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        colorFilter = ColorFilter.tint(OnAccent)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "刷新电量",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    private companion object {
        val Accent = Color(0xFFA8C7FA)
        val OnAccent = Color(0xFF0B2B52)
    }
}