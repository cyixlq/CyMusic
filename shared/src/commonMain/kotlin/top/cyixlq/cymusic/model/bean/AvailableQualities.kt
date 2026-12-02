package top.cyixlq.cymusic.model.bean

/**
 * 本期可用音质（技术方案 4.3，全项目唯一定义）。
 *
 * 设置页默认音质、下载音质菜单、播放选择的 `sourceQualities` 都必须基于这一集合。
 * `Quality` 枚举保留全部四档，过滤只发生在候选集合这一层。
 * `flac24bit` 因后端 502 暂时过滤（M0 收口决议）；恢复时只修改此处。
 */
val AVAILABLE_QUALITIES: Set<Quality> = setOf(Quality.FLAC, Quality.K320, Quality.K128)

/** 候选音质 = 平台声明 ∩ 本期可用；保持 [Quality] 从高到低的声明顺序。 */
fun availableQualitiesOf(declared: Collection<Quality>): List<Quality> =
    Quality.entries.filter { it in AVAILABLE_QUALITIES && it in declared }
