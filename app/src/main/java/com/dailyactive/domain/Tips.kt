package com.dailyactive.domain

import java.time.LocalDate

/** A short line for the Home tip card. [kind] picks the card's eyebrow and accent. */
data class Tip(val kind: TipKind, val text: String)

enum class TipKind(val label: String) {
    Motivation("Motivation"),
    Hiking("Hiking"),
    Jogging("Jogging"),
    Riding("Riding safety"),
    Recovery("Recovery"),
    Hydration("Hydration"),
}

/** The local tip library. Order is part of the daily rotation, so append new tips at the end. */
object Tips {
    private fun m(text: String) = Tip(TipKind.Motivation, text)
    private fun h(text: String) = Tip(TipKind.Hiking, text)
    private fun j(text: String) = Tip(TipKind.Jogging, text)
    private fun r(text: String) = Tip(TipKind.Riding, text)
    private fun rec(text: String) = Tip(TipKind.Recovery, text)
    private fun w(text: String) = Tip(TipKind.Hydration, text)

    val all: List<Tip> = listOf(
        m("Twenty minutes still counts. Show up, even small."),
        h("Start a hike slower than feels right. Your legs will thank you on the way down."),
        j("Run at a pace you could chat at. Easy miles build the engine."),
        r("Do a quick T-CLOCS check before you ride: tyres, controls, lights, oil, chassis, stand."),
        rec("Sleep is training too. Most of your progress happens overnight."),
        w("Drink a glass of water before you head out, not just after."),
        m("You don't need motivation every day. You need a habit on the days you don't have it."),
        h("Tell someone your route and when you expect to be back."),
        j("Shorten your stride on hills and let your arms drive you up."),
        r("Assume no driver has seen you. Ride to be seen and leave yourself an exit."),
        rec("A rest day is part of the plan, not a break from it."),
        w("Pale yellow is the goal. Dark urine means drink more."),
        m("Streaks are built one ordinary day at a time."),
        h("Pack the ten essentials, even for a short trail. Weather turns fast up high."),
        j("Swap one run a week for a slow, longer one. Patience pays."),
        r("Gear up for the slide, not the ride: jacket, gloves, boots, helmet. Every time."),
        rec("Easy walking the day after a hard effort helps your legs recover faster than sitting."),
        w("On long efforts, sip a little every 15–20 minutes rather than gulping."),
        m("The hardest part is the first five minutes. Start, then decide."),
        h("Use trekking poles on steep descents to spare your knees."),
        j("New shoes? Mix them in over a couple of weeks instead of all at once."),
        r("Cold tyres grip less. Take the first few corners gently."),
        rec("Stretch when you're warm, after the session, not before it."),
        w("Hot day? Add a pinch of electrolytes to your bottle on longer outings."),
        m("Compare yourself with last month, not with anyone else."),
        h("Turn around time matters more than the summit. Pick it before you start."),
        j("Land with your foot under your hips, not out in front of you."),
        r("Look where you want to go. The bike follows your eyes."),
        rec("Sore for more than a few days? Back off. Pain is information."),
        w("Coffee counts toward fluids, but water should still be most of it."),
        m("Active people aren't more disciplined. They made it easier to begin."),
        h("Break in new boots on short walks before the big trip."),
        j("Warm up with five minutes of brisk walking or easy jogging."),
        r("Keep a two-second gap. Make it four in the rain."),
        rec("Protein within a couple of hours after training helps muscles rebuild."),
        w("Carry water you can reach without stopping, and you'll actually drink it."),
        m("Put your shoes by the door tonight. Tomorrow-you will notice."),
        h("Step over rocks and roots, not on them, especially when they're wet."),
        j("Run by effort on hot days, not by pace. Heat makes everything harder."),
        r("Tired eyes miss things. Take a break every hour or two on long rides."),
        rec("Foam rolling for five minutes beats an hour you never do."),
        w("Thirst lags behind need. Drink before you feel it on long efforts."),
        m("Bad weather is just a different kind of session."),
        h("Go up the steep bits in small steps. Save the big strides for the flat."),
        j("Add strides: four 20-second pickups after an easy run sharpen your form."),
        r("Wet painted lines and manhole covers are ice-slick. Ride around them."),
        rec("Two hard days in a row? Make the third one easy."),
        w("Eat water too: fruit and veg help you stay hydrated."),
        m("Every session you log is a vote for the person you're becoming."),
        h("Leave no trace: pack out everything you pack in."),
        j("Breathe out longer than you breathe in when you feel your chest tighten."),
        r("Check your mirrors and do a head check before every lane change."),
        rec("Legs heavy for days? Look at your sleep and food before adding more training."),
        w("Weigh yourself before and after a long sweaty run. Every kilo lost is about a litre to replace."),
        m("Done is better than perfect. A short walk beats a skipped workout."),
        h("Start early on hot days. Mornings are cooler and the trails are quieter."),
        j("Your easy days should feel easy. Save the effort for the days that ask for it."),
        r("Ride your own pace in a group. Never ride faster than you can see."),
        rec("A gentle yoga or mobility session is a perfect active recovery day."),
        w("Alcohol dehydrates. Drink a glass of water for every drink the night before a big day."),
        m("Plan tomorrow's session tonight. Decisions are easier in advance."),
        h("Check the forecast for the summit, not the town at the bottom."),
        j("Run the first half slightly slower than the second. Negative splits feel great."),
        r("Squeeze the brakes progressively. Grabbing them unsettles the bike."),
        rec("Listen to your resting heart rate. A few beats high can mean you need rest."),
        w("Start every morning with a big glass of water before coffee."),
    )

    /**
     * The tip for [date], [skip] tips further along. The rotation is a pure function of the date, so
     * everyone sees the same tip all day, and it moves to the next one at midnight.
     */
    fun forDate(date: LocalDate, skip: Int = 0): Tip = all[indexFor(date, skip, all.size)]

    /** Index in a list of [count] for [date]: walks the list with a step coprime to [count] so neighbours vary. */
    fun indexFor(date: LocalDate, skip: Int, count: Int): Int {
        require(count > 0)
        val step = stepFor(count)
        val day = date.toEpochDay()
        return Math.floorMod(day * step + skip, count.toLong()).toInt()
    }

    private fun stepFor(count: Int): Long {
        var step = 7L
        while (gcd(step, count.toLong()) != 1L) step++
        return step
    }

    private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
}
