package com.locator.app.core.route

import android.util.Xml
import com.locator.app.core.geo.Geo
import com.locator.app.core.geo.GeoPoint
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.util.Locale

/**
 * 路线点的存储格式：`lat,lon;lat,lon`。
 *
 * 不用 JSON 是因为它还要和 GPX 互转，纯数字串解析更快、也不会因为字段名变化而失效。
 * 6 位小数约 0.1 米精度，对模拟定位完全够用。
 */
object RoutePoints {

    fun encode(points: List<GeoPoint>): String =
        points.joinToString(";") { String.format(Locale.US, "%.6f,%.6f", it.lat, it.lon) }

    fun decode(raw: String): List<GeoPoint> {
        if (raw.isBlank()) return emptyList()
        return raw.split(';').mapNotNull { seg ->
            val parts = seg.split(',')
            if (parts.size != 2) return@mapNotNull null
            val lat = parts[0].trim().toDoubleOrNull() ?: return@mapNotNull null
            val lon = parts[1].trim().toDoubleOrNull() ?: return@mapNotNull null
            GeoPoint(lat, lon).takeIf { it.isValid() }
        }
    }

    /** 折线总长度（米），用于列表上展示「约 2.4 km」 */
    fun distance(points: List<GeoPoint>): Double {
        if (points.size < 2) return 0.0
        var sum = 0.0
        for (i in 0 until points.size - 1) sum += Geo.distanceMeters(points[i], points[i + 1])
        return sum
    }
}

/**
 * GPX 1.1 的极简读写。
 *
 * 只做「轨迹」这一件事：读 `<trkpt>` / `<rtept>`，写 `<trk><trkseg><trkpt>`。
 * 不处理航点、路线、扩展字段——模拟定位用不上，多做只会带来解析失败的面。
 *
 * 用系统自带的 XmlPullParser，不引第三方库：GPX 结构简单，解析器本身也够稳。
 */
object GpxCodec {

    data class Track(val name: String, val points: List<GeoPoint>)

    /** 单条路线最多保留 2000 个点。1Hz 推送下这已经是半小时以上的轨迹，再多只会让编辑页卡 */
    const val MAX_POINTS = 2000

    /**
     * 解析 GPX 文本。
     *
     * 容错优先：命名空间前缀、属性顺序、缺少 name 都不影响；实在没有轨迹点才抛异常。
     */
    fun parse(xml: String): Track {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        val points = ArrayList<GeoPoint>(256)
        var name = ""
        var inTrack = false
        var sawTrackPoint = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name?.lowercase(Locale.US)) {
                        "trk" -> inTrack = true

                        "name" -> if (inTrack && name.isBlank()) {
                            name = runCatching { parser.nextText() }.getOrDefault("").trim()
                        }

                        "trkpt", "rtept" -> {
                            val lat = attr(parser, "lat")?.toDoubleOrNull()
                            val lon = attr(parser, "lon")?.toDoubleOrNull()
                            if (lat != null && lon != null) {
                                val p = GeoPoint(lat, lon)
                                if (p.isValid()) {
                                    points += p
                                    sawTrackPoint = true
                                }
                            }
                            if (points.size >= MAX_POINTS) {
                                event = XmlPullParser.END_DOCUMENT
                                continue
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("trk", ignoreCase = true)) inTrack = false
                }
            }
            event = parser.next()
        }

        if (!sawTrackPoint) throw IllegalArgumentException("文件里没有轨迹点")
        if (points.size < 2) throw IllegalArgumentException("轨迹点太少，至少需要 2 个")
        return Track(name = name, points = points)
    }

    /** 生成 GPX 1.1，Geo 时间戳不写：模拟轨迹没有真实时间，写了反而会被当成数据源 */
    fun build(name: String, points: List<GeoPoint>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"Locator\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        append("  <trk>\n")
        append("    <name>").append(escape(name.ifBlank { "Locator Route" })).append("</name>\n")
        append("    <trkseg>\n")
        for (p in points) {
            append(
                String.format(
                    Locale.US,
                    "      <trkpt lat=\"%.6f\" lon=\"%.6f\"/>\n",
                    p.lat, p.lon
                )
            )
        }
        append("    </trkseg>\n")
        append("  </trk>\n")
        append("</gpx>\n")
    }

    private fun attr(parser: XmlPullParser, name: String): String? {
        parser.getAttributeValue(null, name)?.let { return it }
        // 少数导出工具会给 lat/lon 加命名空间前缀，这里按后缀兜底匹配
        for (i in 0 until parser.attributeCount) {
            if (parser.getAttributeName(i).equals(name, ignoreCase = true)) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private fun escape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
