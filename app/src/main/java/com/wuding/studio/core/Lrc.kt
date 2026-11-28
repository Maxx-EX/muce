package com.wuding.studio.core

/** 极简 LRC 解析：只认 [mm:ss.xx] 行，够滚动歌词用 */
object Lrc {

    data class Line(val timeMs: Long, val text: String)

    private val tag = Regex("""\[(\d{1,2}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

    fun parse(raw: String): List<Line> {
        val out = ArrayList<Line>()
        for (line in raw.lineSequence()) {
            val times = tag.findAll(line).mapNotNull { timeOf(it) }.toList()
            if (times.isEmpty()) continue
            val text = line.replace(tag, "").trim()
            if (text.isEmpty()) continue
            for (t in times) out.add(Line(t, text))
        }
        return out.sortedBy { it.timeMs }
    }

    private fun timeOf(m: MatchResult): Long? {
        val min = m.groupValues[1].toLongOrNull() ?: return null
        val sec = m.groupValues[2].toLongOrNull() ?: return null
        val fracRaw = m.groupValues[3]
        val frac = if (fracRaw.isEmpty()) 0L else (fracRaw.padEnd(3, '0').take(3).toLongOrNull() ?: 0L)
        return (min * 60 + sec) * 1000 + frac
    }

    fun indexAt(lines: List<Line>, positionMs: Int): Int {
        if (lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.size - 1
        var res = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].timeMs <= positionMs) {
                res = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return res
    }
}
