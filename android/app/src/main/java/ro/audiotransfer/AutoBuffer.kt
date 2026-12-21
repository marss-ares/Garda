package ro.audiotransfer

/**
 * Calculează automat buffer-ul minim fără sacadări.
 *
 * Pentru fiecare pachet comparăm momentul sosirii cu momentul „ideal” (seq × durata pachetului).
 * Diferența variază din cauza Wi-Fi-ului (jitter). Buffer-ul trebuie să acopere aproape toate
 * întârzierile: luăm percentila 99 din ultimele ~1000 de pachete, plus o rezervă mică.
 * Creștem imediat când rețeaua se înrăutățește și scădem încet (ca să nu oscileze).
 */
class AutoBuffer {
    private val n = 1000
    private val rel = DoubleArray(n)
    private var count = 0
    private var idx = 0
    private var sinceCalc = 0
    private var lastUnderrun = 0L
    private var lastDecrease = 0L

    /** Buffer-ul țintă curent, în ms. */
    @Volatile var targetMs = 40.0
        private set

    fun reset() {
        count = 0; idx = 0; sinceCalc = 0
    }

    private var lastArrivalNs = 0L

    fun onPacket(arrivalNs: Long, seq: Long, frameMs: Double) {
        // pauză lungă (pe PC nu cântă nimic, sistemul oprește fluxul): reluăm măsurătoarea
        if (arrivalNs - lastArrivalNs > 250_000_000L) reset()
        lastArrivalNs = arrivalNs
        rel[idx] = arrivalNs / 1e6 - seq * frameMs
        idx = (idx + 1) % n
        if (count < n) count++
        if (++sinceCalc < 25 || count < 50) return
        sinceCalc = 0

        var min = Double.MAX_VALUE
        for (i in 0 until count) if (rel[i] < min) min = rel[i]
        val j = DoubleArray(count) { rel[it] - min }
        j.sort()
        val p99 = j[((count - 1) * 0.99).toInt()]
        val want = (p99 + frameMs + 4.0).coerceIn(8.0, 300.0)

        val now = System.currentTimeMillis()
        if (want > targetMs) {
            targetMs = want // rețeaua s-a înrăutățit: creștem imediat
        } else if (now - lastUnderrun > 5000 && now - lastDecrease > 500) {
            // stabil: coborâm încet, cel mult 1 ms la 0.5 s
            targetMs = maxOf(want, targetMs - 1.0)
            lastDecrease = now
        }
    }

    /** Buffer-ul s-a golit (sacadare): mărim imediat. */
    fun onUnderrun() {
        targetMs = minOf(targetMs + 15.0, 300.0)
        lastUnderrun = System.currentTimeMillis()
    }
}
