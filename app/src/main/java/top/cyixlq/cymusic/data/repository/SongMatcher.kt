package top.cyixlq.cymusic.data.repository

import top.cyixlq.cymusic.model.bean.Song

/**
 * 换源候选的匹配与排序（对标 lx-music-mobile 的 `musicSdk/index.js#findMusic`）。
 *
 * 换源最容易出的问题是「换到一首同名的其它版本」：live 换到录音室、原曲换到伴奏、
 * 原唱换成翻唱。对标项目的做法是两道闸门：
 *
 * 1. **时长闸门**：时长差超过 5 秒直接排除。不同版本最稳定的区分点就是时长。
 * 2. **版本标记闸门**：歌名里出现「live / 伴奏 / 翻唱 / remix…」等标记时，
 *    候选歌名必须也带同名标记，反之亦然。这一条拦的是同名不同版本。
 *
 * 过了闸门再按「歌名/歌手/专辑/时长」的组合分九档优先级排序，
 * 每个平台取排在最前的一首作为该平台的最佳候选。
 */
object SongMatcher {

    /** 允许的时长差（秒）：对标 `isEqualsInterval` 的阈值。 */
    const val DURATION_TOLERANCE_SEC = 5L

    /**
     * 版本标记词表（对标 `versionChars`）。
     *
     * 分组的用途只是可读性，匹配时是一张平表：
     * 原曲与候选在**任一**标记上的「是否包含」必须一致。
     */
    private val VERSION_CHARS: List<String> = listOf(
        // 伴奏 / 无人声
        "instrumental", "inst", "karaoke", "backing track", "minus one", "minus vocal",
        "no vocal", "off vocal", "vocal removed",
        "伴奏", "伴唱", "卡拉ok", "纯音乐", "无人声", "去人声", "消音",
        "オフボーカル", "インスト", "반주", "노래방",
        // 现场
        "live", "concert", "tour", "festival", "stage", "session",
        "现场", "演唱会", "巡演", "音乐会", "ライブ", "공연", "라이브",
        // 翻唱
        "cover", "tribute", "rendition", "remake",
        "翻唱", "致敬", "改编", "カバー", "커버",
        // 混音
        "remix", "mix", "club", "dance", "extended", "house", "edm", "dj", "dub", "trap",
        "混音", "重混", "电音", "リミックス", "리믹스",
        // 原声 / 不插电
        "acoustic", "unplugged", "stripped",
        "原声", "不插电", "アコースティック", "어쿠스틱",
        // Demo
        "demo", "小样", "试听", "デモ", "데모",
        // 速度变化
        "slowed", "slowed reverb", "sped up", "speed up", "nightcore",
        "慢速", "加速", "变速", "ナイトコア",
        // 特殊乐器版
        "piano", "guitar", "orchestra", "symphony", "violin",
        "钢琴", "吉他", "管弦乐", "小提琴", "ピアノ", "ギター", "피아노", "기타",
    )

    /**
     * 从 [candidates] 中挑出与 [origin] 最匹配的歌，按匹配度从高到低。
     *
     * 不做「只留一首」的裁剪：界面需要展示备选让用户自己判断，
     * 只是把最可能的那首排在最前面并默认选中。
     */
    fun rank(origin: Song, candidates: List<Song>): List<Song> {
        val fMusicName = normalize(origin.name)
        val fSinger = normalize(sortSingers(origin.artist))
        val fAlbumName = normalize(origin.album.orEmpty())
        val originSec = origin.duration / 1000

        // 第一道闸门：时长。原曲时长未知（0）时放行，否则没法换源到任何结果。
        val pool = candidates.filter { candidate ->
            if (originSec <= 0L || candidate.duration <= 0L) return@filter true
            Math.abs(originSec - candidate.duration / 1000) <= DURATION_TOLERANCE_SEC
        }.toMutableList()

        // 第二道闸门：歌名必须互相关联。归一化后一方包含另一方即可。
        // 缺了这条，同长度但完全不同的歌（如都 4:33 的《偷情》与《一生所爱》）会被当成候选。
        if (fMusicName.isNotEmpty()) {
            pool.removeAll { candidate ->
                val name = normalize(candidate.name)
                name.isEmpty() || !(name.contains(fMusicName) || fMusicName.contains(name))
            }
        }

        // 第三道闸门：版本标记。用各自归一化后的歌名比较。
        pool.removeAll { candidate ->
            val name = normalize(candidate.name)
            VERSION_CHARS.any { char -> name.contains(char) != fMusicName.contains(char) }
        }

        return prioritize(
            pool = pool,
            originName = fMusicName,
            originSinger = fSinger,
            originAlbum = fAlbumName,
            originSec = originSec,
        )
    }

    /** 候选的归一化字段，一档一档筛的时候不必反复重算。 */
    private class Candidate(
        val song: Song,
        val name: String,
        val singer: String,
        val album: String,
        val sec: Long,
    )

    /**
     * 九档优先级（对标 `newResult.push` 的顺序）。
     *
     * 每档把命中的从池子里挑出来接到结果尾部，越靠前说明信息吻合得越多；
     * 全部档位走完仍未选中的按平台原始顺序追加，保证结果不丢歌。
     */
    private fun prioritize(
        pool: MutableList<Song>,
        originName: String,
        originSinger: String,
        originAlbum: String,
        originSec: Long,
    ): List<Song> {
        val workList = pool.map { candidate ->
            Candidate(
                song = candidate,
                name = normalize(candidate.name),
                singer = normalize(sortSingers(candidate.artist)),
                album = normalize(candidate.album.orEmpty()),
                sec = candidate.duration / 1000,
            )
        }.toMutableList()

        val result = ArrayList<Song>(workList.size)

        // 与对标 `sortMusic` 一致：从尾部扫描，命中即搬出，再翻转回原始顺序。
        // 差异：同一档内部再按「专辑是否吻合、时长差是否更小」排序——
        // 对标项目在一档内直接保留各平台返回顺序，同档候选里常常先出现专辑不符的那条，
        // 用户看到的默认推荐就会是错的。
        fun takeBy(predicate: (Candidate) -> Boolean) {
            val picked = ArrayList<Candidate>()
            for (index in workList.indices.reversed()) {
                val item = workList[index]
                if (predicate(item)) {
                    picked += item
                    workList.removeAt(index)
                }
            }
            picked.asReversed()
                .sortedWith(
                    compareByDescending<Candidate> { originAlbum.isNotEmpty() && it.album == originAlbum }
                        .thenBy { item ->
                            if (originSec <= 0L || item.sec <= 0L) 0L else Math.abs(originSec - item.sec)
                        },
                )
                .forEach { result += it.song }
        }

        val sameName = { c: Candidate -> c.name == originName }
        val sameSinger = { c: Candidate -> originSinger.isNotEmpty() && c.singer == originSinger }
        val sameAlbum = { c: Candidate -> originAlbum.isNotEmpty() && c.album == originAlbum }
        val sameInterval = { c: Candidate -> originSec > 0L && c.sec == originSec }

        takeBy { sameSinger(it) && sameName(it) && sameInterval(it) }
        takeBy { sameName(it) && sameSinger(it) && sameAlbum(it) }
        takeBy { sameSinger(it) && sameName(it) }
        takeBy { sameName(it) && sameInterval(it) }
        takeBy { sameSinger(it) && sameInterval(it) }
        takeBy { sameInterval(it) }
        takeBy { sameName(it) }
        takeBy { sameSinger(it) }
        takeBy { sameAlbum(it) }
        result += workList.map { it.song }
        return result
    }

    /**
     * 严格判定「就是同一首歌」——用于**没有人工复核**的场合（批量换源、历史锚点回填）。
     *
     * 与 [rank] 的区别：rank 只是把最像的排前面，最终由用户确认；
     * 这里一旦判真就会直接改写歌单，所以只接受两种强证据：
     *
     * - 歌名与歌手归一后都完全一致；或
     * - 时长完全一致（秒级，不是 5 秒容差）+ 歌名互含 + 歌手互含。
     *
     * 只靠「歌名互含 + 时长接近」的弱匹配一律不认——真机上出现过同名同长度的
     * 《偷情》被换成《一生所爱》。用「互含」而不是「相等」是为了容忍
     * 「晴天」vs「晴天 电影版」、「周杰伦」vs「周杰伦、方文山」这类写法差异。
     */
    internal fun isSameSong(origin: Song, candidate: Song): Boolean {
        val name = normalize(origin.name)
        if (name.isEmpty()) return false
        val singer = normalize(sortSingers(origin.artist))
        val otherName = normalize(candidate.name)
        val otherSinger = normalize(sortSingers(candidate.artist))

        val sameName = name == otherName
        val sameSinger = singer.isNotEmpty() && singer == otherSinger
        if (sameName && sameSinger) return true

        val originSec = origin.duration / 1000
        val candidateSec = candidate.duration / 1000
        val exactDuration = originSec > 0L && originSec == candidateSec
        val nameRelated = otherName.isNotEmpty() && (otherName.contains(name) || name.contains(otherName))
        val singerRelated = singer.isNotEmpty() && otherSinger.isNotEmpty() &&
            (otherSinger.contains(singer) || singer.contains(otherSinger))
        return exactDuration && nameRelated && singerRelated
    }

    /**
     * 歌手名归一：多歌手按分隔符拆开后排序再拼回。
     *
     * 各平台把「周杰伦、方文山」和「方文山、周杰伦」当成两首歌，
     * 排序后比较才能认出是同一批人。
     */
    internal fun sortSingers(singer: String): String {
        if (!SINGER_SEPARATORS.containsMatchIn(singer)) return singer
        return singer.split(SINGER_SEPARATORS)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sorted()
            .joinToString("、")
    }

    /**
     * 去掉空白与常见标点并转小写（对标 `filterStr`）。
     *
     * 各平台对同一首歌的写法差异集中在这些字符上：「《晴天》」「晴天 (Live)」「晴天-」。
     */
    internal fun normalize(text: String): String {
        if (text.isEmpty()) return ""
        val builder = StringBuilder(text.length)
        text.lowercase().forEach { char ->
            if (char !in IGNORED_CHARS && !char.isWhitespace()) builder.append(char)
        }
        return builder.toString()
    }

    private val SINGER_SEPARATORS = Regex("[、&;；/,，|]")

    private val IGNORED_CHARS: Set<Char> = setOf(
        '\'', '"', '.', ',', '，', '`', '~', '-', '<', '>', '|', '/', ']', '[', '!', '！',
        '(', ')', '（', '）', '《', '》', '「', '」', '【', '】', '·', '：', ':', '、',
    )
}
