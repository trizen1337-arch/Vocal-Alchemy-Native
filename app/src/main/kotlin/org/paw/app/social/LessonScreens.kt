package org.paw.app.social

import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.paw.app.BuildConfig
import org.paw.app.ui.Colors

// The picture lessons: one step a page, with a circle around what to tap. They come with the app
// (assets/lessons, made by tutorial/cards/app.py on claude/tutorial-pictures), so they open without a
// connection and without an account. The website shows the same ones: web/public/js/lessons.js.

class LessonStep(val say: String, val more: String?, val picture: String)
class Lesson(val id: String, val title: String, val about: String, val steps: List<LessonStep>)
class LessonGroup(val title: String, val lessons: List<Lesson>)

/** What is in assets/lessons/lessons.json. [on] is the one switch: while it is off nothing in the app leads here. */
class Lessons(val on: Boolean, val groups: List<LessonGroup>) {
    val all get() = groups.flatMap { it.lessons }

    companion object {
        @Volatile private var kept: Lessons? = null

        fun of(context: Context): Lessons = kept ?: read(context.assets.open("lessons/lessons.json").use { it.readBytes().decodeToString() }).also { kept = it }

        /** The copies for trying things out show them before the switch is turned. */
        fun shown(context: Context): Boolean = BuildConfig.STAGING_PREVIEW || BuildConfig.OFFLINE_PREVIEW || runCatching { of(context).on }.getOrDefault(false)

        fun read(text: String): Lessons {
            val o = JSONObject(text)
            fun <T> JSONObject.each(name: String, make: (JSONObject) -> T): List<T> = getJSONArray(name).let { a -> List(a.length()) { make(a.getJSONObject(it)) } }
            return Lessons(o.getBoolean("on"), o.each("groups") { g ->
                LessonGroup(g.getString("title"), g.each("lessons") { l ->
                    Lesson(l.getString("id"), l.getString("title"), l.getString("about"), l.each("steps") { s ->
                        LessonStep(s.getString("say"), s.optString("more").ifBlank { null }, s.getString("picture"))
                    })
                })
            })
        }
    }
}

/** The list of lessons, and the one that is open over it. [done] and [onDone] keep which ones were finished on this phone. */
@Composable
fun LessonsPage(done: (String) -> Boolean, onDone: (String) -> Unit, onBack: () -> Unit, first: String? = null, firstStep: Int = 0) {
    val context = LocalContext.current
    val lessons = remember { Lessons.of(context) }
    var open by rememberSaveable { mutableStateOf(first) }
    val list = rememberLazyListState()
    val now = lessons.all.firstOrNull { it.id == open }
    if (now != null) {
        BackHandler { open = null }
        val next = lessons.all.getOrNull(lessons.all.indexOf(now) + 1)
        androidx.compose.runtime.key(now.id) {
            LessonPage(now, next, if (now.id == first) firstStep else 0, onDone = { onDone(now.id) }, onNext = { open = it }, onBack = { open = null })
        }
        return
    }
    Box(Modifier.fillMaxSize().background(Colors.bg), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize().safeDrawingPadding()) {
            TopBar("Lessons", onBack, close = true)
            LazyColumn(Modifier.fillMaxSize().testTag("lessons"), state = list, contentPadding = PaddingValues(bottom = 30.dp)) {
                item { Text("Each one is a few taps. Look for the circle.", style = Type.body.copy(color = Colors.dim), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                for (g in lessons.groups) {
                    item(key = g.title) { Section(g.title) }
                    items(g.lessons, key = { it.id }) { l -> LessonRow(l, done(l.id)) { open = l.id } }
                }
            }
        }
    }
}

@Composable
private fun LessonRow(l: Lesson, done: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("lesson-${l.id}").heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(32.dp).clip(CircleShape).background(if (done) Colors.on else Colors.raised), contentAlignment = Alignment.Center) {
        if (done) Icon(Glyph.Check, Colors.ink, 18.dp) else Text(l.id, style = Type.title.copy(fontSize = 14.sp))
    }
    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
        Text(l.title, style = Type.title)
        Text(l.about, style = Type.small)
    }
    Text(if (done) "Done" else "${l.steps.size} steps", style = Type.small)
}

@Composable
private fun LessonPage(l: Lesson, next: Lesson?, from: Int, onDone: () -> Unit, onNext: (String) -> Unit, onBack: () -> Unit) {
    val pages = rememberPagerState(from.coerceIn(0, l.steps.lastIndex)) { l.steps.size }
    val scope = rememberCoroutineScope()
    val last = pages.currentPage == l.steps.lastIndex
    LaunchedEffect(last) { if (last) onDone() }
    Box(Modifier.fillMaxSize().background(Colors.bg), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize().safeDrawingPadding()) {
            TopBar(l.title, onBack, subtitle = "Step ${pages.currentPage + 1} of ${l.steps.size}")
            Bar((pages.currentPage + 1f) / l.steps.size, Modifier.padding(horizontal = 16.dp))
            HorizontalPager(pages, Modifier.weight(1f).testTag("lesson-pages")) { i ->
                val s = l.steps[i]
                Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
                    Text(s.say, style = Type.h1)
                    if (s.more != null) Text(s.more, style = Type.body.copy(color = Colors.dim), modifier = Modifier.padding(top = 4.dp))
                    Picture(s.picture, Modifier.weight(1f).fillMaxWidth().padding(top = 12.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (pages.currentPage > 0) Push("Back", { scope.launch { pages.animateScrollToPage(pages.currentPage - 1) } }, Modifier.weight(1f), look = Look.Quiet)
                when {
                    !last -> Push("Next", { scope.launch { pages.animateScrollToPage(pages.currentPage + 1) } }, Modifier.weight(1f))
                    next != null -> Push("Next lesson", { onNext(next.id) }, Modifier.weight(1f))
                    else -> Push("Done", onBack, Modifier.weight(1f))
                }
            }
        }
    }
}

/** What to do is written over it, so to a screen reader the picture says nothing more. */
@Composable
private fun Picture(name: String, modifier: Modifier) {
    val context = LocalContext.current
    val shown by produceState<ImageBitmap?>(null, name) {
        value = withContext(Dispatchers.IO) { runCatching { context.assets.open("lessons/$name").use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull() }
    }
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        shown?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize()) }
    }
}
