package app.cineark.tv.feature.home

/**
 * 锚定在卡片旁的就地上下文菜单定位结果（像素坐标 + 缩放动画锚点）。
 */
data class AnchoredCardMenuPlacement(
    val x: Int,
    val y: Int,
    val pivotX: Float,
    val pivotY: Float,
)

/**
 * 计算锚定在被长按卡片旁的紧凑上下文菜单坐标：
 * - [preferSidePlacement] = false（手机触控）：优先紧贴卡片正下方（左半屏左对齐、右半屏右对齐）；
 *   若下方超出安全区则自动翻转至卡片正上方；若上下空间皆不足则贴近较宽一侧并夹紧在安全区内。
 * - [preferSidePlacement] = true（TV 遥控器）：优先紧贴卡片右侧（顶对齐）；
 *   若右侧越界则自动翻转至卡片左侧，避免最右列被裁切。
 * - 若锚点矩形无效（宽高 <= 0），优雅回退到容器居中。
 */
fun computeAnchoredCardMenuPlacement(
    anchorLeft: Int,
    anchorTop: Int,
    anchorRight: Int,
    anchorBottom: Int,
    menuWidth: Int,
    menuHeight: Int,
    containerWidth: Int,
    containerHeight: Int,
    gapPx: Int,
    horizontalMarginPx: Int,
    topSafeMarginPx: Int,
    bottomSafeMarginPx: Int,
    preferSidePlacement: Boolean,
): AnchoredCardMenuPlacement {
    val safeLeft = horizontalMarginPx.coerceAtLeast(0)
    val safeTop = topSafeMarginPx.coerceAtLeast(0)
    val maxX = (containerWidth - menuWidth - safeLeft).coerceAtLeast(safeLeft)
    val maxY = (containerHeight - menuHeight - bottomSafeMarginPx.coerceAtLeast(0)).coerceAtLeast(safeTop)

    if (anchorRight <= anchorLeft || anchorBottom <= anchorTop) {
        val cx = ((containerWidth - menuWidth) / 2).coerceIn(safeLeft, maxX)
        val cy = ((containerHeight - menuHeight) / 2).coerceIn(safeTop, maxY)
        return AnchoredCardMenuPlacement(x = cx, y = cy, pivotX = 0.5f, pivotY = 0.5f)
    }

    if (preferSidePlacement) {
        val rightX = anchorRight + gapPx
        val leftX = anchorLeft - menuWidth - gapPx
        val fitsRight = rightX + menuWidth <= containerWidth - safeLeft
        val fitsLeft = !fitsRight && leftX >= safeLeft
        val x = when {
            fitsRight -> rightX
            fitsLeft -> leftX
            else -> ((anchorLeft + anchorRight - menuWidth) / 2).coerceIn(safeLeft, maxX)
        }
        val y = anchorTop.coerceIn(safeTop, maxY)
        val pivotX = when {
            fitsRight -> 0f
            fitsLeft -> 1f
            else -> 0.5f
        }
        val pivotY = if (y + menuHeight <= anchorBottom + gapPx) 0.18f else 0.5f
        return AnchoredCardMenuPlacement(x = x, y = y, pivotX = pivotX, pivotY = pivotY)
    }

    val anchorCenterX = (anchorLeft + anchorRight) / 2
    val alignLeft = anchorCenterX <= containerWidth / 2
    val rawX = if (alignLeft) anchorLeft else (anchorRight - menuWidth)
    val x = rawX.coerceIn(safeLeft, maxX)

    val belowY = anchorBottom + gapPx
    val aboveY = anchorTop - menuHeight - gapPx
    val bottomLimit = (containerHeight - bottomSafeMarginPx.coerceAtLeast(0)).coerceAtLeast(safeTop)
    val fitsBelow = belowY + menuHeight <= bottomLimit
    val fitsAbove = aboveY >= safeTop
    val y: Int
    val placedBelow: Boolean
    when {
        fitsBelow -> {
            y = belowY.coerceIn(safeTop, maxY)
            placedBelow = true
        }
        fitsAbove -> {
            y = aboveY.coerceIn(safeTop, maxY)
            placedBelow = false
        }
        else -> {
            val spaceBelow = bottomLimit - anchorBottom
            val spaceAbove = anchorTop - safeTop
            if (spaceBelow >= spaceAbove) {
                y = belowY.coerceIn(safeTop, maxY)
                placedBelow = true
            } else {
                y = aboveY.coerceIn(safeTop, maxY)
                placedBelow = false
            }
        }
    }
    return AnchoredCardMenuPlacement(
        x = x,
        y = y,
        pivotX = if (alignLeft) 0.12f else 0.88f,
        pivotY = if (placedBelow) 0f else 1f,
    )
}
