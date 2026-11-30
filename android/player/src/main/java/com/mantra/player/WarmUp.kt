package com.mantra.player

/**
 * v19, WARMING THE SOUND before the first touch: a throwaway core of the same kind plays a busy few seconds into
 * nothing (strikes, hands, a finger on a bell, stop, the longest space, the limiter), so every part of the sound code
 * has already run and been compiled by the phone when the first real strike comes. Nothing is heard.
 */
object WarmUp {
    fun run(make: () -> SoundCore, burst: Int, seconds: Double = 3.0) {
        val core = make().also { it.keepWarm() }
        val bus = Limiter(core.rate)
        val l = FloatArray(burst); val r = FloatArray(burst)
        val w = floatArrayOf(1f, 0.6f, 0.3f)
        val blocks = (seconds * core.rate / burst).toInt()
        val every = maxOf(1, core.rate / 20 / burst)                 // something happens twenty times a second
        core.setParam(Param.SPACE, 1.0)                              // v24: the longest space, its convolution runs too
        var step = 0
        for (b in 0 until blocks) {
            if (b % every == 0) {
                core.strike(step % 3, 1f, (step % 5) / 4f, ((step % 7) - 3) / 4f)
                when (step % 10) {
                    1 -> core.handDown(1, w)
                    3 -> core.handMove(1, w)
                    5 -> core.handUp(1)
                    6 -> core.handTapAt(2, w)
                    7 -> core.touchDown(3, 0, 0.2f)
                    9 -> core.touchUp(3)
                }
                step++
            }
            if (b == blocks * 2 / 3) core.stopAll()
            core.render(l, r, burst)
            bus.process(l, r, burst)
        }
        core.close()
    }
}
