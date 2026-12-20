package app.cineark.tv.feature.player

/**
 * TV 遥控按键状态持有器：记录当前按下的键并在窗口失焦时执行清理回调。
 */
class TvKeyState {

    private val pressed = mutableSetOf<Int>()

    private var cleanup: (() -> Unit)? = null

    fun onKey(keyCode: Int, down: Boolean) {
        if (down) pressed.add(keyCode) else pressed.remove(keyCode)
    }

    fun onLostFocus(action: () -> Unit) {
        cleanup = action
    }

    fun clear() {
        pressed.clear()
        cleanup?.invoke()
        cleanup = null
    }

    val hasPressedKeys: Boolean get() = pressed.isNotEmpty()
}
