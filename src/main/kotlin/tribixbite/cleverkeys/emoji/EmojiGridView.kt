package tribixbite.cleverkeys

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.util.AttributeSet
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.TextView
import androidx.emoji2.text.EmojiCompat
import kotlin.math.abs

class EmojiGridView(context: Context, attrs: AttributeSet?) :
    GridView(context, attrs), AdapterView.OnItemClickListener, AdapterView.OnItemLongClickListener {

    private var emojiArray: List<Emoji> = emptyList()

    /**
     * Told which category the grid shows (null while it shows search results), so the category
     * row can mark it. Declared before `init`, which already picks a group.
     */
    var onGroupShown: ((Int?) -> Unit)? = null
    private val lastUsed: MutableMap<Emoji, Int> = mutableMapOf()
    // Use the actual cell's themed paint, including system font fallback. A grid is
    // recreated on theme changes, so cached answers cannot outlive its typeface.
    private val glyphPaint by lazy {
        EmojiView(ContextThemeWrapper(context, R.style.emojiGridButton)).paint
    }
    private val glyphSupport = mutableMapOf<Emoji, Boolean>()
    private val textEmoticons by lazy {
        // The final resource group contains text faces, including two-character
        // ASCII faces and kaomoji that a punctuation-count heuristic misclassifies.
        Emoji.getEmojisByGroup(Emoji.getNumGroups() - 1).toHashSet()
    }
    private var saveScheduled = false  // Debounce flag for saveLastUsed

    /**
     * The runtime theme's cell text colour, or null for the XML theme's `emoji_color`.
     * Runtime themes inflate on a fixed base style (dark), so without this a light runtime
     * theme drew the text faces white on a light pane (device pass 2026-11-18).
     */
    private var cellTextColor: Int? = null

    // #41 v8: Reference to search manager for bypassing search routing on emoji selection
    private var searchManager: EmojiSearchManager? = null
    // #41 v10: Reference to service for suggestion bar messages (Toast suppressed on Android 13+ IME)
    private var service: CleverKeysService? = null

    // v1.2.6: Tooltip manager for displaying emoji names on long-press
    // Uses PopupWindow for reliable display within IME context
    private val tooltipManager: EmojiTooltipManager by lazy { EmojiTooltipManager(context) }
    private val tooltipDismissHandler = android.os.Handler(android.os.Looper.getMainLooper())
    // Skin-tone long-press picker. `emojiPool` is the uncollapsed list backing the grid
    // currently shown (only populated for ordinary categories; empty for search/last-used,
    // which are never collapsed, so the picker never opens there).
    private val variantPickerManager: EmojiVariantPickerManager by lazy { EmojiVariantPickerManager(context) }
    // Two-person gestures (handshake, holding hands, a couple) get the richer
    // WhatsApp-style two-row picker instead of a single flat row of 20-25 variants.
    private val pairedTonePickerManager: EmojiPairedTonePickerManager by lazy { EmojiPairedTonePickerManager(context) }
    private var emojiPool: List<Emoji> = emptyList()
    // The skin tone picked last for each emoji family (key: Emoji.strippedBase, value: a
    // Fitzpatrick modifier). A family missing here shows its default variant.
    private var preferredTones: MutableMap<String, Int> = mutableMapOf()

    /**
     * Set the search manager reference.
     * #41 v8: Needed to temporarily disable search routing when emoji is selected.
     */
    fun setSearchManager(manager: EmojiSearchManager) {
        this.searchManager = manager
    }

    /**
     * Set the service reference.
     * #41 v10: Needed for showing emoji name in suggestion bar on long-press.
     */
    fun setService(service: CleverKeysService) {
        this.service = service
    }

    init {
        Emoji.init(context.resources)
        // Before the first filter: see EmojiCompatGlyphs.ensureLoading.
        EmojiCompatGlyphs.ensureLoading()
        onItemClickListener = this
        onItemLongClickListener = this  // Long-press shows emoji name in tooltip
        loadLastUsed()
        preferredTones = loadPreferredTones()
        setEmojiGroup(if (lastUsed.isEmpty()) 0 else GROUP_LAST_USE)
        setupScrollListener()  // v1.2.6: Dismiss tooltip on scroll
        // The keyword index loads when the pane opens, before its search bar can take a query, not at
        // keyboard start (2026-11-26 memory analysis, candidate 5). Off the main thread; once per process.
        EmojiKeywordIndex.prewarm(context)
    }

    // What the grid shows now, so it can be re-filtered once EmojiCompat finishes loading.
    private var shownGroup = GROUP_LAST_USE
    private var shownQuery: String? = null

    /**
     * #181: EmojiCompat (androidx.emoji2, initialised by androidx.startup when a font provider
     * exists) loads its font asynchronously. Until it settles, renderability answers are not
     * cached; when it finishes, the current grid is filtered again so emoji it can draw appear.
     */
    private val emojiCompatLoaded = object : EmojiCompat.InitCallback() {
        override fun onInitialized() = refilter()
        override fun onFailed(throwable: Throwable?) = refilter()
    }

    private fun refilter() {
        post {
            glyphSupport.clear()
            shownQuery?.let { searchEmojis(it) } ?: setEmojiGroup(shownGroup)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (EmojiCompatGlyphs.isLoading()) EmojiCompat.get().registerInitCallback(emojiCompatLoaded)
    }

    override fun onDetachedFromWindow() {
        settleAnimator?.end()
        hidePeek()
        // EmojiCompat is a process singleton: never let it hold this view.
        if (EmojiCompat.isConfigured()) EmojiCompat.get().unregisterInitCallback(emojiCompatLoaded)
        super.onDetachedFromWindow()
    }

    /**
     * Draw every cell, the ones shown now and every one created later (a category switch, a
     * search, a recycled cell), in [color]. Called by the pane's runtime-theme repaint.
     */
    fun setCellTextColor(color: Int) {
        cellTextColor = color
        for (i in 0 until childCount) (getChildAt(i) as? TextView)?.setTextColor(color)
        (adapter as? EmojiViewAdapter)?.notifyDataSetChanged()
    }

    fun setEmojiGroup(group: Int) {
        shownGroup = group
        shownQuery = null
        emojiArray = if (group == GROUP_LAST_USE) {
            getLastEmojis()
        } else if (group == GROUP_SEARCH) {
            emptyList() // Will be populated by search
        } else {
            Emoji.getEmojisByGroup(group)
        }
        emojiArray = emojiArray.filter(::isRenderable)
        // Last-used and search stay uncollapsed (history and matches should show exactly what
        // they are); ordinary categories collapse skin-tone variants to one cell each.
        if (group == GROUP_LAST_USE || group == GROUP_SEARCH) {
            emojiPool = emptyList()
        } else {
            emojiPool = emojiArray
            emojiArray = Emoji.collapseSkinTones(emojiArray, preferredTones)
        }
        adapter = EmojiViewAdapter(context, emojiArray) { cellTextColor }
        onGroupShown?.invoke(if (group == GROUP_SEARCH) null else group)
    }

    /** The category shown now, or null while the grid shows search results. */
    val currentGroup: Int?
        get() = if (shownQuery != null || shownGroup == GROUP_SEARCH) null else shownGroup

    // ---- Sideways drag on the grid pages between categories ---------------------------------
    //
    // The grid follows the finger and the neighbouring category slides in beside it (a second,
    // display-only grid in the same frame), so half of one and half of the next can be on screen.
    // On release it settles on the nearer one (a quick flick also counts). The categories run right
    // to left in the row (recent first): dragging to the right brings the next one in from the
    // left, as when paging an RTL book; dragging to the left goes back. No wrap-around; at the
    // ends the grid only gives a little, with resistance.

    private var dragMode = DRAG_NONE
    private var dragDownX = 0f
    private var dragDownY = 0f
    private var dragOriginX = 0f
    private var dragDx = 0f
    // Finger speed across the screen (px/s), smoothed, from screen coordinates: the grid itself
    // moves under the finger, so the events' own (view-local) x cannot be used while dragging.
    private var dragVelocityX = 0f
    private var dragLastRawX = 0f
    private var dragLastTime = 0L
    private var peekGrid: GridView? = null
    private var peekGroup: Int? = null
    private var settleAnimator: ValueAnimator? = null
    private val touchSlopPx: Int by lazy { ViewConfiguration.get(context).scaledTouchSlop }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // Screen coordinates throughout: the view-local ones shift as the grid follows the finger.
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                settleAnimator?.end() // a settle still running ends where it was going
                dragDownX = ev.rawX
                dragDownY = ev.rawY
                // Search results are not a category: nothing to page between.
                dragMode = if (currentGroup != null) DRAG_UNDECIDED else DRAG_NONE
                dragVelocityX = 0f
                dragLastRawX = ev.rawX
                dragLastTime = ev.eventTime
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragMode == DRAG_UNDECIDED) {
                    val dx = ev.rawX - dragDownX
                    val dy = ev.rawY - dragDownY
                    if (abs(dx) > touchSlopPx || abs(dy) > touchSlopPx) {
                        // Decided once per gesture: mostly sideways pages, mostly up/down scrolls.
                        if (abs(dx) > abs(dy)) startDrag(ev) else dragMode = DRAG_VERTICAL
                    }
                }
                if (dragMode == DRAG_HORIZONTAL) {
                    trackVelocity(ev)
                    updateDrag(ev.rawX - dragOriginX)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasDragging = dragMode == DRAG_HORIZONTAL
                if (wasDragging) {
                    // A finger that rested before letting go has no flick left in it.
                    if (ev.eventTime - dragLastTime > VELOCITY_STALE_MS) dragVelocityX = 0f
                    finishDrag(released = ev.actionMasked == MotionEvent.ACTION_UP)
                }
                dragMode = DRAG_NONE
                if (wasDragging) return true
            }
        }
        if (dragMode == DRAG_HORIZONTAL) return true
        return super.dispatchTouchEvent(ev)
    }

    private fun trackVelocity(ev: MotionEvent) {
        val dt = ev.eventTime - dragLastTime
        if (dt > 0) {
            val instant = (ev.rawX - dragLastRawX) / dt * 1000f
            dragVelocityX = 0.5f * dragVelocityX + 0.5f * instant
        }
        dragLastRawX = ev.rawX
        dragLastTime = ev.eventTime
    }

    private fun superDispatch(ev: MotionEvent): Boolean = super.dispatchTouchEvent(ev)

    /** The gesture is a sideways drag: the grid gets a cancel (no tap, long press or scroll). */
    private fun startDrag(ev: MotionEvent) {
        dragMode = DRAG_HORIZONTAL
        dragOriginX = ev.rawX
        dragLastRawX = ev.rawX
        dragLastTime = ev.eventTime
        dragVelocityX = 0f
        dragDx = 0f
        val cancel = MotionEvent.obtain(ev)
        cancel.action = MotionEvent.ACTION_CANCEL
        superDispatch(cancel)
        cancel.recycle()
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun groupOrder(): List<Int> {
        val order = ArrayList<Int>()
        order.add(GROUP_LAST_USE)
        for (i in 0 until Emoji.getNumGroups()) order.add(i)
        return order
    }

    /** The category beside the one shown (the next when [toNext]), or null at an end. */
    private fun neighborGroup(toNext: Boolean): Int? {
        val current = currentGroup ?: return null
        val order = groupOrder()
        val index = order.indexOf(current)
        if (index < 0) return null
        return order.getOrNull(if (toNext) index + 1 else index - 1)
    }

    private fun emojisFor(group: Int): List<Emoji> {
        val list = (if (group == GROUP_LAST_USE) getLastEmojis() else Emoji.getEmojisByGroup(group))
            .filter(::isRenderable)
        return if (group == GROUP_LAST_USE) list else Emoji.collapseSkinTones(list, preferredTones)
    }

    private fun updateDrag(rawDx: Float) {
        if (rawDx == 0f) return // no direction yet
        val w = width.toFloat().coerceAtLeast(1f)
        val toNext = rawDx > 0
        val target = neighborGroup(toNext)
        val dx: Float
        if (target == null) {
            dx = rawDx * END_RESISTANCE
            hidePeek()
        } else {
            dx = rawDx.coerceIn(-w, w)
            showPeek(target, toNext, w)
        }
        dragDx = dx
        translationX = dx
        peekGrid?.translationX = if (toNext) dx - w else dx + w
    }

    /** A display-only copy of this grid, laid out like it, for the neighbouring category. */
    private fun buildPeek(): GridView = GridView(context).apply {
        numColumns = GridView.AUTO_FIT
        columnWidth = this@EmojiGridView.requestedColumnWidth
        verticalSpacing = this@EmojiGridView.verticalSpacing
        horizontalSpacing = this@EmojiGridView.requestedHorizontalSpacing
        background = this@EmojiGridView.background?.constantState?.newDrawable()?.mutate()
        isClickable = false
        isFocusable = false
        overScrollMode = View.OVER_SCROLL_NEVER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    private fun showPeek(group: Int, toNext: Boolean, w: Float) {
        val frame = parent as? ViewGroup ?: return
        val peek = peekGrid ?: buildPeek().also { peekGrid = it }
        if (peekGroup != group) {
            peek.adapter = EmojiViewAdapter(context, emojisFor(group)) { cellTextColor }
            peekGroup = group
        }
        if (peek.parent == null) {
            peek.translationX = if (toNext) -w else w // off to its side until the next move
            frame.addView(peek, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    private fun hidePeek() {
        val peek = peekGrid ?: return
        (peek.parent as? ViewGroup)?.removeView(peek)
        peekGroup = null // its list may be out of date by the next drag
    }

    /** Let go: settle on the nearer category (or the shown one again), a quick flick counts too. */
    private fun finishDrag(released: Boolean) {
        val w = width.toFloat().coerceAtLeast(1f)
        val vx = dragVelocityX
        val toNext = dragDx > 0
        val target = neighborGroup(toNext)
        val flingPx = FLING_DP_PER_SECOND * resources.displayMetrics.density
        val commit = released && target != null && peekGroup == target &&
            (abs(dragDx) > w * COMMIT_FRACTION || (abs(vx) > flingPx && (vx > 0) == toNext))
        val from = translationX
        val to = if (commit) (if (toNext) w else -w) else 0f
        val animator = ValueAnimator.ofFloat(from, to)
        animator.duration = (SETTLE_MS * (abs(to - from) / w).coerceIn(0.35f, 1f)).toLong()
        animator.interpolator = DecelerateInterpolator()
        animator.addUpdateListener { va ->
            val x = va.animatedValue as Float
            translationX = x
            peekGrid?.translationX = if (toNext) x - w else x + w
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                settleAnimator = null
                translationX = 0f
                if (commit && target != null) {
                    searchManager?.onCategorySelected()
                    setEmojiGroup(target)
                }
                hidePeek()
            }
        })
        settleAnimator = animator
        animator.start()
    }

    /**
     * #41: Search emojis by name and display results.
     * @param query The search query
     * @return Number of results found
     */
    fun searchEmojis(query: String): Int {
        shownQuery = query
        emojiArray = if (query.isBlank()) {
            getLastEmojis() // Show last used when empty
        } else {
            Emoji.searchByName(query)
        }
        emojiArray = emojiArray.filter(::isRenderable)
        adapter = EmojiViewAdapter(context, emojiArray) { cellTextColor }
        onGroupShown?.invoke(null)
        return emojiArray.size
    }

    /**
     * #181: hide an emoji only when nothing can draw it. The emoji cells render through
     * EmojiCompat when it is loaded ([EmojiCompatGlyphs.process]; its downloadable font can be
     * newer than the system font), so a sequence it supports counts as drawable even when the
     * system font lacks it. Without EmojiCompat (e.g. no font provider), the system font decides.
     */
    private fun isRenderable(emoji: Emoji): Boolean {
        glyphSupport[emoji]?.let { return it }
        val renderable = EmojiGlyphSupport.hasDisplayGlyph(
            emoji.kv().getString(), emoji in textEmoticons
        ) { glyphPaint.hasGlyph(it) || EmojiCompatGlyphs.supports(it) }
        if (!EmojiCompatGlyphs.isLoading()) glyphSupport[emoji] = renderable
        return renderable
    }

    override fun onItemClick(parent: AdapterView<*>?, v: View, pos: Int, id: Long) {
        insertEmoji(emojiArray[pos])
    }

    /**
     * Shared by a plain tap and a pick from a skin-tone popup ([fromPicker]). A toned emoji
     * becomes the remembered tone of its own family; choosing the default in a popup clears it.
     */
    private fun insertEmoji(emoji: Emoji, fromPicker: Boolean = false) {
        rememberTone(emoji, fromPicker)
        val config = Config.globalConfig()
        val used = lastUsed[emoji]
        lastUsed[emoji] = (used ?: 0) + 1

        // #41 v8: Temporarily disable search routing so emoji goes to app, not search bar
        searchManager?.onEmojiSelected()

        config.handler?.key_up(emoji.kv(), Pointers.Modifiers.EMPTY)

        // #41 v8: Re-enable search routing for continued searching
        searchManager?.onEmojiInserted()

        scheduleSaveLastUsed()
    }

    private fun rememberTone(emoji: Emoji, fromPicker: Boolean) {
        val tone = Emoji.uniformToneOf(emoji)
        val newTone = when {
            tone != null -> tone
            Emoji.hasTone(emoji) -> return // mixed-tone pair: no single tone to remember
            fromPicker -> null             // the default was picked on purpose
            else -> return                 // a plain emoji typed from the grid says nothing
        }
        val family = Emoji.strippedBase(emoji)
        if (newTone == preferredTones[family]) return
        if (newTone == null) preferredTones.remove(family) else preferredTones[family] = newTone
        savePreferredTones()
        // After the popup that called us has gone: its anchor cell is about to be replaced.
        post { showCollapsedWithPreferredTone() }
    }

    /** Re-picks each category cell's variant for the current tone, keeping the scroll spot. */
    private fun showCollapsedWithPreferredTone() {
        if (emojiPool.isEmpty()) return // search and last-used are never collapsed
        val first = firstVisiblePosition
        emojiArray = Emoji.collapseSkinTones(emojiPool, preferredTones)
        adapter = EmojiViewAdapter(context, emojiArray) { cellTextColor }
        setSelection(first)
    }

    // Stored as "<modifier code point>:<family>" strings; no emoji family contains a ':'.
    private fun savePreferredTones() {
        try {
            tonePreferences().edit()
                .putStringSet(TONES_PREF, preferredTones.map { (family, tone) -> "$tone:$family" }.toSet())
                .apply()
        } catch (_: Exception) {
        }
    }

    private fun loadPreferredTones(): MutableMap<String, Int> {
        val tones = mutableMapOf<String, Int>()
        try {
            val prefs = tonePreferences()
            // The single global tone an earlier build kept is not used any more.
            if (prefs.contains("tone")) prefs.edit().remove("tone").apply()
            for (entry in prefs.getStringSet(TONES_PREF, null) ?: return tones) {
                val parts = entry.split(":", limit = 2)
                if (parts.size != 2) continue
                val tone = parts[0].toIntOrNull()?.takeIf { it in Emoji.SKIN_TONES } ?: continue
                tones[parts[1]] = tone
            }
        } catch (_: Exception) {
        }
        return tones
    }

    // Its own file: the last-use file's entries are all "count-emoji" pairs.
    private fun tonePreferences(): SharedPreferences =
        context.getSharedPreferences("emoji_skin_tone", Context.MODE_PRIVATE)

    /**
     * Debounced save - batches rapid emoji selections into single write
     */
    private fun scheduleSaveLastUsed() {
        if (saveScheduled) return
        saveScheduled = true
        postDelayed({
            saveScheduled = false
            saveLastUsed()
        }, 500)  // 500ms debounce
    }

    /**
     * v1.2.6: Long-press handler to show emoji name in tooltip popup.
     * Uses PopupWindow for reliable display within IME context (Toast has issues).
     */
    override fun onItemLongClick(parent: AdapterView<*>?, view: View?, pos: Int, id: Long): Boolean {
        if (pos < 0 || pos >= emojiArray.size || view == null) return false

        val emoji = emojiArray[pos]

        // Collapsed grid cells backed by more than one skin-tone variant open a picker
        // instead of the name tooltip. `emojiPool` is only non-empty for ordinary
        // categories (see setEmojiGroup), so search and last-used keep the old behaviour.
        if (emojiPool.isNotEmpty()) {
            val variants = Emoji.variantsFor(emoji, emojiPool)
            if (variants.size > 1) {
                tooltipDismissHandler.removeCallbacksAndMessages(null)
                tooltipManager.dismiss()
                if (Emoji.isPairedToneFamily(variants)) {
                    val base = Emoji.strippedBase(emoji)
                    pairedTonePickerManager.show(view, base, variants) { picked -> insertEmoji(picked, fromPicker = true) }
                } else {
                    variantPickerManager.show(view, variants) { picked -> insertEmoji(picked, fromPicker = true) }
                }
                return true
            }
        }

        val emojiStr = emoji.kv().getString()
        val name = Emoji.getEmojiName(emojiStr) ?: "unknown"

        // Show tooltip anchored to the pressed emoji cell
        tooltipManager.show(view, emojiStr, name)

        // Auto-dismiss after 2 seconds
        tooltipDismissHandler.removeCallbacksAndMessages(null)
        tooltipDismissHandler.postDelayed({
            tooltipManager.dismiss()
        }, 2000)

        return true  // Consume the event
    }

    /**
     * Set up scroll listener to dismiss tooltip when scrolling.
     */
    private fun setupScrollListener() {
        setOnScrollListener(object : OnScrollListener {
            override fun onScrollStateChanged(view: android.widget.AbsListView?, scrollState: Int) {
                if (scrollState != OnScrollListener.SCROLL_STATE_IDLE) {
                    tooltipDismissHandler.removeCallbacksAndMessages(null)
                    tooltipManager.dismiss()
                }
            }

            override fun onScroll(
                view: android.widget.AbsListView?,
                firstVisibleItem: Int,
                visibleItemCount: Int,
                totalItemCount: Int
            ) {
                // Not needed
            }
        })
    }

    private fun getLastEmojis(): List<Emoji> {
        val list = lastUsed.keys.toMutableList()
        list.sortByDescending { lastUsed[it] ?: 0 }
        return list
    }

    private fun saveLastUsed() {
        val edit = try {
            emojiSharedPreferences().edit()
        } catch (_: Exception) {
            return
        }

        val set = lastUsed.map { (emoji, count) ->
            "$count-${emoji.kv().getString()}"
        }.toSet()

        edit.putStringSet(LAST_USE_PREF, set)
        edit.apply()
    }

    private fun loadLastUsed() {
        lastUsed.clear()
        val prefs = try {
            emojiSharedPreferences()
        } catch (_: Exception) {
            return
        }

        val lastUseSet = prefs.getStringSet(LAST_USE_PREF, null) ?: return

        for (emojiData in lastUseSet) {
            val data = emojiData.split("-", limit = 2)
            if (data.size != 2) continue

            val emoji = Emoji.getEmojiByString(data[1]) ?: continue
            lastUsed[emoji] = data[0].toIntOrNull() ?: continue
        }
    }

    private fun emojiSharedPreferences(): SharedPreferences {
        return context.getSharedPreferences("emoji_last_use", Context.MODE_PRIVATE)
    }

    /**
     * One grid cell. A plain [TextView], not `AppCompatTextView`: the IME's theme is never a
     * Theme.AppCompat, so every AppCompat cell logged a `ThemeUtils` error from its constructor
     * (~149 per session). The only AppCompat feature the cells used, EmojiCompat rendering, is
     * applied explicitly in [setEmoji].
     */
    @SuppressLint("AppCompatCustomView") // see above: AppCompat cannot work in the IME's theme
    class EmojiView(context: Context) : TextView(context) {
        private var defaultTextSize: Float = 0f
        private val density = context.resources.displayMetrics.density

        init {
            // Store the default text size from theme for regular emojis
            defaultTextSize = textSize
            // Ensure single line for emoticons
            maxLines = 1
            isSingleLine = true
            // Add vertical padding to prevent overlap between rows
            val verticalPadding = (4 * density).toInt()
            val horizontalPadding = (2 * density).toInt()
            setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
            // Ensure minimum height for consistent row spacing
            minHeight = (36 * density).toInt()
            // #118: ellipsize is set per-cell in setEmoji() — only emoticons
            // truncate; real emojis must clip so wider-than-cell glyphs on
            // high-DPI / custom-font devices don't collapse to "…".
        }

        fun setEmoji(emoji: Emoji) {
            val emojiStr = emoji.kv().getString()
            text = EmojiCompatGlyphs.process(emojiStr)

            // Detect text emoticons (multi-character, ASCII-based like kaomoji)
            // Regular emojis: short strings mostly made of surrogate pairs or high codepoints
            // Emoticons: longer strings with ASCII characters like :) or ¯\_(ツ)_/¯
            val isTextEmoticon = isEmoticon(emojiStr)

            if (isTextEmoticon) {
                // Scale text size based on emoticon length to fit in cell
                // Column width is ~45sp, emoticons can be 2-20+ chars
                val len = emojiStr.length
                val scaledSize = when {
                    len <= 3 -> 14f   // Short: :) :D
                    len <= 6 -> 11f   // Medium: ;-) :-P
                    len <= 10 -> 8f   // Long: (╯°□°)
                    else -> 6f        // Very long: ¯\_(ツ)_/¯
                }
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, scaledSize)
                ellipsize = android.text.TextUtils.TruncateAt.END
            } else {
                // Regular emoji - use default size from theme
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, defaultTextSize)
                // #118: clip wider-than-cell emoji glyphs instead of collapsing
                // them to "…" on high-DPI / custom-font devices.
                ellipsize = null
            }
        }

        /**
         * Detect if a string is a text emoticon vs a Unicode emoji.
         * Text emoticons contain ASCII punctuation/letters, while emojis are mostly
         * high Unicode codepoints (surrogate pairs) or emoji symbols (U+1F000+).
         */
        private fun isEmoticon(str: String): Boolean {
            if (str.length <= 2) return false  // Single emoji can be 1-2 chars (with variation selector)

            // Count ASCII printable chars (common in emoticons)
            var asciiCount = 0
            var emojiCount = 0
            for (char in str) {
                when {
                    char.code in 0x20..0x7E -> asciiCount++  // ASCII printable
                    Character.isHighSurrogate(char) || Character.isLowSurrogate(char) -> emojiCount++
                    char.code >= 0x2600 -> emojiCount++  // Unicode symbols/emoji
                }
            }

            // If more ASCII than emoji codepoints, it's likely an emoticon
            return asciiCount > emojiCount
        }
    }

    class EmojiViewAdapter(
        context: Context,
        private val emojiArray: List<Emoji>?,
        /** The grid's runtime-theme cell colour, read per cell; null keeps the XML colour. */
        private val textColor: () -> Int? = { null },
    ) : BaseAdapter() {

        private val buttonContext = ContextThemeWrapper(context, R.style.emojiGridButton)

        override fun getCount(): Int {
            return emojiArray?.size ?: 0
        }

        override fun getItem(pos: Int): Any? {
            return emojiArray?.get(pos)
        }

        override fun getItemId(pos: Int): Long = pos.toLong()

        override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? EmojiView) ?: EmojiView(buttonContext)
            emojiArray?.get(pos)?.let { view.setEmoji(it) }
            textColor()?.let(view::setTextColor)
            return view
        }
    }

    companion object {
        private const val DRAG_NONE = 0
        private const val DRAG_UNDECIDED = 1
        private const val DRAG_HORIZONTAL = 2
        private const val DRAG_VERTICAL = 3
        /** How far across (of the grid's width) a drag must reach to settle on the neighbour. */
        private const val COMMIT_FRACTION = 0.35f
        /** A flick at least this fast (dp per second) settles on the neighbour at any distance. */
        private const val FLING_DP_PER_SECOND = 500f
        private const val SETTLE_MS = 220f
        private const val VELOCITY_STALE_MS = 80L
        /** How much of the finger's travel the grid follows at the first / last category. */
        private const val END_RESISTANCE = 0.25f

        const val GROUP_LAST_USE = -1
        const val GROUP_SEARCH = -2  // #41: Search mode
        private const val LAST_USE_PREF = "emoji_last_use"
        private const val TONES_PREF = "tones"
    }
}

/** EmojiCompat's view of a sequence, when it is configured and loaded (#181). */
internal object EmojiCompatGlyphs {
    fun isLoading(): Boolean =
        EmojiCompat.isConfigured() && EmojiCompat.get().loadState == EmojiCompat.LOAD_STATE_LOADING

    /**
     * Start loading EmojiCompat's font when nothing has. emoji2's own initializer configures it
     * with a manual load strategy and calls `load()` when the process first has a resumed
     * activity, which a keyboard process may never have: the state then stays "default", the
     * picker hides every emoji the system font lacks (the newest ones), and none of them can show
     * through EmojiCompat's font. A no-op once loading, loaded or failed; safe to call often.
     */
    fun ensureLoading() {
        if (!EmojiCompat.isConfigured()) return
        val compat = EmojiCompat.get()
        if (compat.loadState != EmojiCompat.LOAD_STATE_DEFAULT) return
        try {
            compat.load()
        } catch (e: IllegalStateException) {
            // Not a manual-load configuration: something else loads it.
        }
    }

    fun supports(text: String): Boolean {
        if (!EmojiCompat.isConfigured()) return false
        val compat = EmojiCompat.get()
        if (compat.loadState != EmojiCompat.LOAD_STATE_SUCCEEDED) return false
        // Int.MAX_VALUE: any emoji version EmojiCompat's metadata knows is acceptable.
        return compat.getEmojiMatch(text, Int.MAX_VALUE) == EmojiCompat.EMOJI_SUPPORTED
    }

    /**
     * [text] with EmojiCompat's spans where its font draws what the system font cannot, as an
     * AppCompat text view would show it; [text] unchanged while EmojiCompat is absent or still
     * loading (the grid re-filters, and so re-processes, once it finishes).
     */
    fun process(text: String): CharSequence {
        if (!EmojiCompat.isConfigured()) return text
        val compat = EmojiCompat.get()
        if (compat.loadState != EmojiCompat.LOAD_STATE_SUCCEEDED) return text
        return try {
            compat.process(text) ?: text
        } catch (e: IllegalStateException) {
            text
        }
    }
}

/** Android-free glyph policy shared by category, recent and search presentation. */
internal object EmojiGlyphSupport {
    /** Check emoji ligatures as a unit, but text faces as separate visible glyphs. */
    fun hasDisplayGlyph(
        text: String,
        isTextEmoticon: Boolean,
        hasGlyph: (String) -> Boolean
    ): Boolean {
        if (text.isEmpty()) return false
        if (!isTextEmoticon) return hasGlyph(text)
        var offset = 0
        while (offset < text.length) {
            val codePoint = text.codePointAt(offset)
            val end = offset + Character.charCount(codePoint)
            // These affect shaping or spacing and need no standalone glyph.
            val type = Character.getType(codePoint)
            if (!Character.isWhitespace(codePoint) &&
                type != Character.FORMAT.toInt() &&
                type != Character.CONTROL.toInt() &&
                codePoint !in 0xFE00..0xFE0F && codePoint !in 0xE0100..0xE01EF &&
                !hasGlyph(text.substring(offset, end))) return false
            offset = end
        }
        return true
    }
}
