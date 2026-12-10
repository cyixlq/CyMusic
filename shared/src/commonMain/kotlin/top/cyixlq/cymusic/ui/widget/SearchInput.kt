package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.clear
import top.cyixlq.cymusic.resources.search

/** 搜索框的固定高度。Material3 的输入框下限是 56dp，顶栏里显得太厚，这里自己画。 */
val SEARCH_INPUT_HEIGHT: Dp = 40.dp

/**
 * 小尺寸圆角搜索框：搜索图标 + 输入区 + 有内容时的清除按钮。
 *
 * Material3 的 OutlinedTextField / SearchBarDefaults.InputField 最小高度是 56dp，
 * 放在顶栏里会顶到 64dp 甚至更高，视觉上很厚。这里用 BasicTextField 自绘，
 * 高度完全由 [SEARCH_INPUT_HEIGHT] 决定。搜索页与歌曲筛选页共用，保证两处一致。
 */
@Composable
fun SearchInput(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
    onClear: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
) {
    // 新 BasicTextField 由 `TextFieldState` 单向驱动（旧重载的 value/onValueChange 已弃用）。
    // 外部 `query` 仍是唯一真源：调用方重置查询词时把状态同步过去；
    // 用户打字时再把状态写回 `onQueryChange`。
    //
    // **`latestQuery` 必须用 `rememberUpdatedState`**，否则形成回环：
    // 点搜索历史 / 热搜会调 `searchSong(word)`，它把 `query` 改成那个词；
    // `LaunchedEffect(query)` 随即把这些字写进 `textFieldState`，
    // 触发下面的 `snapshotFlow`。若这里直接闭包捕获 `query`，读到的还是**旧值**，
    // `latest != query` 成立 → 把这次**外部**改动当成用户输入回传给调用方，
    // 调用方（`SearchViewModel.onQueryChanged`）于是重新请求联想，
    // 刚收起的联想列表又冒出来盖住搜索结果（QA #21）。
    // `rememberUpdatedState` 让闭包读到最新的 `query`，外部同步因此不会回声。
    val textFieldState = rememberTextFieldState(query)
    val latestQuery by rememberUpdatedState(query)

    LaunchedEffect(query) {
        if (textFieldState.text.toString() != query) {
            textFieldState.setTextAndPlaceCursorAtEnd(query)
        }
    }
    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }.collect { latest ->
            if (latest != latestQuery) onQueryChange(latest)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(SEARCH_INPUT_HEIGHT)
            .clip(RoundedCornerShape(percent = 50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(Res.drawable.search),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp)
                // mergeDescendants 让占位文字并入输入节点：测试按占位文字定位后能直接输入。
                .semantics(mergeDescendants = true) {},
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                state = textFieldState,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = LocalTextStyle.current.copy(
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = {
                    // 输入法「搜索」键：只回调，不执行默认的收起键盘/移焦。
                    onSearch()
                },
                modifier = (if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }).fillMaxWidth(),
                decorator = TextFieldDecorator { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = placeholder,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                },
            )
        }
        if (query.isNotEmpty() && onClear != null) {
            IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) {
                Icon(
                    painter = painterResource(Res.drawable.clear),
                    contentDescription = stringResource(Res.string.clear),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
