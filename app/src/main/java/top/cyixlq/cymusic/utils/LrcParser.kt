package top.cyixlq.cymusic.utils

import top.cyixlq.cymusic.model.bean.LyricItem
import top.cyixlq.cymusic.model.bean.getSentenceContent

// 参考LMusic https://github.com/cy745/lmusic
object LrcParser {
  /**
   * 匹配[00:00.00]格式时间标签的正则表达式
   */
  private val REGEX_TIME = Regex("\\[(\\d\\d):(\\d\\d)\\.(\\d{1,5})]")

  /**
   * 匹配<00:00.00>格式时间标签的正则表达式
   */
  private val REGEX_TIME_EX = Regex("<(\\d\\d):(\\d\\d)\\.(\\d{1,5})>")

  /**
   * 解析LRC格式的歌词字符串
   * @param lyric LRC格式的歌词字符串
   * @return 解析后的歌词项列表
   */
  fun parse(lyric: String?): List<LyricItem> {
    if (lyric?.isEmpty() == true) return emptyList()

    // 首先将所有句子按单句进行解析（保留文件原始顺序，不排序）
    val mainEntryList = parseLrc(lyric)
      ?.takeIf(Collection<*>::isNotEmpty)
      ?: return emptyList()

    // 按文件原始顺序遍历，处理"译文与下一句歌词时间戳相同"的情况：
    //
    // 歌词结构示例：
    //   [T1] 英文A          ← 歌词行
    //   [T2] 中文A（A的译）  ← 译文行，时间戳 = 下一句歌词的时间
    //   [T2] 英文B          ← 下一句歌词行，与译文时间戳相同
    //
    // 规律：当第 N 行与第 N+1 行时间戳相同时，
    //       第 N 行是第 N-1 行（上一句歌词）的译文，第 N+1 行才是新歌词。
    // 因此，发现连续两行时间相同时，将前一行（N）作为再前一行（N-1）的翻译，
    // 后一行（N+1）作为独立新歌词行加入结果。
    val result = mutableListOf<LyricItem>()
    var i = 0
    while (i < mainEntryList.size) {
      val current = mainEntryList[i]
      val next = mainEntryList.getOrNull(i + 1)

      if (next != null && current.time == next.time) {
        // current 是上一句歌词的译文，next 是新歌词行
        // 将 current 作为 result 最后一项的翻译
        val translationText = when (current) {
          is LyricItem.WordsLyric -> current.getSentenceContent()
          is LyricItem.NormalLyric -> current.content
        }
        val last = result.lastOrNull()
        if (last != null) {
          val merged = when (last) {
            is LyricItem.WordsLyric -> last.copy(
              translation = listOf(
                LyricItem.WordsLyric.Translation(translationText, "unknown")
              )
            )
            is LyricItem.NormalLyric -> last.copy(translation = translationText)
          }
          result[result.lastIndex] = merged
        }
        // next 作为新歌词行加入
        result.add(next)
        i += 2
      } else {
        result.add(current)
        i += 1
      }
    }

    // 按时间排序并添加索引 key
    return result
      .sortedBy { it.time }
      .mapIndexed { index, item ->
        when (item) {
          is LyricItem.WordsLyric -> item.copy(key = "$index${item.key}")
          is LyricItem.NormalLyric -> item.copy(key = "$index${item.key}")
        }
      }
  }

  /**
   * 从文本解析歌词
   * @param lrcText LRC格式的歌词文本
   * @return 解析后的歌词项列表
   */
  private fun parseLrc(lrcText: String?): List<LyricItem>? {
    if (lrcText.isNullOrEmpty()) return null
    var lyricText = lrcText.trim()
    if (lyricText.isEmpty()) return null

    if (lyricText.startsWith("\uFEFF")) {
      lyricText = lyricText.replace("\uFEFF", "")
    }

    // 针对传入 Language="Media Monkey Format"; Lyrics="......"; 的情况
    if (lyricText.contains("Lyrics=\"")) {
      lyricText = lyricText.substringAfter("Lyrics=\"")
        .substringBeforeLast("\";")
    }

    return lyricText
      .split("\n")
      .toTypedArray()
      .mapNotNull { parseLine(it)?.takeIf(Collection<*>::isNotEmpty) }
      .flatten()
  }

  /**
   * 解析一行歌词
   * @param line LRC格式的一行歌词
   * @return 解析后的歌词项列表
   */
  private fun parseLine(line: String): List<LyricItem>? {
    var lyricLine = line
    if (lyricLine.isEmpty()) return null

    lyricLine = lyricLine.trim { it <= ' ' }

    // [00:17.65]让我掉下眼泪的
    // [00:17.65]让我掉下眼泪的[00:19.66]
    var findResult = REGEX_TIME
      .findAll(lyricLine)
      .toList()

    // 当歌词中有一个[00:00.000]类型的时间标签时尝试匹配<00:00.000>格式的时间标签
    if (findResult.size == 1) {
      val temp = REGEX_TIME_EX
        .findAll(lyricLine)
        .toList()

      // 当存在<00:00.000>格式的时间标签时，则使用<00:00.000>格式的时间标签
      if (temp.isNotEmpty()) {
        findResult = temp
      }
    }

    // 若没有时间标签，则返回 null
    if (findResult.isEmpty()) {
      return null
    }

    // 拆分歌词和时间标签
    val textSplits = mutableListOf<LrcContentItem>()
    for (i in findResult.indices) {
      val item = findResult[i]
      textSplits.add(LrcContentItem.TimeTag(timeTagToTime(item.value)))

      val endIndex = findResult.getOrNull(i + 1)?.range?.first ?: (lyricLine.lastIndex + 1)
      val startIndex = item.range.last + 1

      if (startIndex <= endIndex) {
        val text = lyricLine.substring(startIndex, endIndex)
        if (text.isNotEmpty()) {
          textSplits.add(LrcContentItem.Text(text))
        }
      }
    }

    // 为歌词单词文本添加开始时间和结束时间
    val words = textSplits.mapIndexedNotNull { index, item ->
      if (item is LrcContentItem.TimeTag) return@mapIndexedNotNull null
      val text = item as? LrcContentItem.Text ?: return@mapIndexedNotNull null

      val startTime = (textSplits.getOrNull(index - 1) as? LrcContentItem.TimeTag)
        ?.time ?: return@mapIndexedNotNull null
      val endTime = (textSplits.getOrNull(index + 1) as? LrcContentItem.TimeTag)
        ?.time ?: startTime

      LyricItem.WordsLyric.WordWithTiming(
        content = text.text,
        startTime = startTime,
        endTime = endTime
      )
    }

    // 若无结果则尽早返回
    if (words.isEmpty()) return emptyList()
    val firstWord = words[0]
    val lastWord = words.last()

    // 若只有一个词/句，且其开始时间等于其结束时间，则认为其就是一个普通句子
    if (words.size == 1 && firstWord.startTime == firstWord.endTime) {
      return listOf(
        LyricItem.NormalLyric(
          content = firstWord.content,
          time = firstWord.startTime,
          key = "${firstWord.startTime}"
        )
      )
    }

    // 否则将其输出为逐字歌词对象
    return listOf(
      LyricItem.WordsLyric(
        words = words,
        translation = emptyList(),
        startTime = firstWord.startTime,
        endTime = lastWord.endTime,
        key = "${firstWord.startTime}"
      )
    )
  }

  /**
   * 负责解析并转换`[00:00.000]`和`<00:00.000>`格式的时间标签
   * @param str 时间标签字符串，格式为[00:00.000]或<00:00.000>
   * @return 转换后的时间戳（毫秒）
   */
  fun timeTagToTime(str: String): Long {

    // 匹配[00:00.00]格式的时间标签
    var timeMatcher = REGEX_TIME.matchEntire(str)
      ?.groupValues
      ?.takeIf { it.isNotEmpty() }

    // 尝试匹配<00:00.00>格式的时间标签
    if (timeMatcher == null) {
      timeMatcher = REGEX_TIME_EX.matchEntire(str)
        ?.groupValues
        ?.takeIf { it.isNotEmpty() }
        ?: return -1L
    }

    val min = timeMatcher.getOrNull(1)!!.toLong()
    val sec = timeMatcher.getOrNull(2)!!.toLong()
    val milString = timeMatcher.getOrNull(3)!!

    var mil = milString.toLong()
    // 如果毫秒是两位数，需要乘以 10，when 新增支持 1 - 6 位毫秒，很多获取的歌词存在不同的毫秒位数
    when (milString.length) {
      1 -> mil *= 100
      2 -> mil *= 10
      4 -> mil /= 10
      5 -> mil /= 100
      6 -> mil /= 1000
    }

    return min * 60 * 1000 + sec * 1000 + mil
  }

  /**
   * LRC内容项元素接口，用于表示时间标签或文本内容
   */
  private sealed interface LrcContentItem {
    /**
     * 时间标签项
     * @param time 时间戳
     */
    data class TimeTag(val time: Long) : LrcContentItem

    /**
     * 文本内容项
     * @param text 文本内容
     */
    data class Text(val text: String) : LrcContentItem
  }
}