package app.lanes.android.engine

import android.content.Context

/** Saved setup. For now the subscription links the user added (one per line); routes come next. */
object PlanStore {
    private const val FILE = "links.txt"

    fun load(ctx: Context): Plan {
        val f = ctx.filesDir.resolve(FILE)
        val exits = if (f.exists()) ShareLink.parseSubscription(f.readText()) else emptyList()
        return Plan(exits = exits)
    }

    fun saveLinks(ctx: Context, text: String) = ctx.filesDir.resolve(FILE).writeText(text)
}
