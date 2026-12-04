package com.tim.reader.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.tim.reader.data.LibraryRepository
import com.tim.reader.data.LibraryState
import com.tim.reader.data.ShelfItem
import com.tim.reader.theme.Level
import com.tim.reader.theme.PillLook
import com.tim.reader.theme.Presets
import com.tim.reader.theme.ShelfStyle
import com.tim.reader.theme.ShelfTheme
import com.tim.reader.theme.Surface
import com.tim.reader.theme.ThemeFiles
import com.tim.reader.theme.ThemeImages
import com.tim.reader.theme.ThemeJson
import com.tim.reader.theme.look
import com.tim.reader.theme.rememberThemeImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The colors a style can set, each opened in turn below its row. */
private enum class ColorSlot(val label: String) {
    Background("Background"),
    TitleBar("Title Bar"),
    TitleText("Title Text"),
    Widget("Widgets"),
    WidgetText("Widget Text"),
    Section("Section Titles"),
    SectionText("Section Text"),
    Button("Buttons"),
    ButtonText("Button Text"),
}

private fun ShelfStyle.color(slot: ColorSlot): Long = when (slot) {
    ColorSlot.Background -> background.color
    ColorSlot.TitleBar -> titleBar.color
    ColorSlot.TitleText -> titleText
    ColorSlot.Widget -> widget
    ColorSlot.WidgetText -> widgetText
    ColorSlot.Section -> section.fill
    ColorSlot.SectionText -> section.text
    ColorSlot.Button -> button.fill
    ColorSlot.ButtonText -> button.text
}

private fun ShelfStyle.with(slot: ColorSlot, color: Long): ShelfStyle = when (slot) {
    ColorSlot.Background -> copy(background = background.copy(color = color))
    ColorSlot.TitleBar -> copy(titleBar = titleBar.copy(color = color))
    ColorSlot.TitleText -> copy(titleText = color)
    ColorSlot.Widget -> copy(widget = color)
    ColorSlot.WidgetText -> copy(widgetText = color)
    ColorSlot.Section -> copy(section = section.copy(fill = color))
    ColorSlot.SectionText -> copy(section = section.copy(text = color))
    ColorSlot.Button -> copy(button = button.copy(fill = color))
    ColorSlot.ButtonText -> copy(button = button.copy(text = color))
}

/**
 * A style, edited the Quartz Lore way: the page itself shows the style as it changes, with a short
 * list of choices underneath. Colors suggest themselves from the background picture.
 */
@Composable
fun StyleEditorScreen(
    name: String,
    start: ShelfTheme,
    isHome: Boolean,
    state: LibraryState,
    header: HeaderActions,
    onSave: (ShelfTheme) -> Unit,
    onClose: () -> Unit,
    /** The shelf being edited, left out of Use on Shelves since Save already covers it. */
    shelfId: String? = null,
) {
    val context = LocalContext.current
    val repository = remember { LibraryRepository.get(context) }
    val scope = rememberCoroutineScope()
    var base by remember { mutableStateOf(start) }
    var style by remember { mutableStateOf(start.look) }
    var naming by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    // Kept here, not in the panel, so folding or turning the screen doesn't close an open color.
    var editing by remember { mutableStateOf<ColorSlot?>(null) }
    val panelScroll = rememberScrollState()
    // The header still works, but asks first when there are changes that would be lost.
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guard(go: () -> Unit): () -> Unit = {
        if (base == start && style == start.look) go() else leaving = go
    }
    val guarded = HeaderActions(
        onHome = guard(header.onHome),
        onImport = guard(header.onImport),
        onShelves = guard(header.onShelves),
        onSettings = guard(header.onSettings),
        onSearch = guard(header.onSearch),
        onSync = guard(header.onSync),
    )

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            val theme = base.copy(style = style)
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    runCatching {
                        val output = context.contentResolver.openOutputStream(uri) ?: error("No output")
                        output.use { ThemeFiles.exportStyle(theme, it) }
                    }.isSuccess
                }
                Toast.makeText(context, if (saved) "Style exported" else "Couldn't export the style", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.use { ThemeFiles.importStyle(it) } }.getOrNull()
                }
                val parsed = text?.let { runCatching { ThemeJson.parse(it) }.getOrNull() }
                if (parsed == null) {
                    Toast.makeText(context, "That file isn't a Quartz Reader style", Toast.LENGTH_SHORT).show()
                } else {
                    base = parsed
                    style = parsed.look
                }
            }
        }
    }

    QuartzFrame(style, guarded) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 700.dp
            val preview: @Composable (Modifier) -> Unit = { modifier ->
                StylePreview(name, style, state, isHome, modifier)
            }
            val panel: @Composable (Modifier) -> Unit = { modifier ->
                StylePanel(
                    style = style,
                    editing = editing,
                    onEditing = { editing = it },
                    scroll = panelScroll,
                    isHome = isHome,
                    presets = Presets.all + state.userPresets,
                    onPreset = { theme ->
                        base = theme
                        style = theme.look
                    },
                    onChange = { style = it },
                    onSaveAs = { naming = true },
                    onCopy = { copying = true },
                    onExport = { export.launch("$name style.zip") },
                    onImport = { import.launch(arrayOf("application/zip", "application/json", "application/octet-stream")) },
                    onCancel = onClose,
                    onSave = { onSave(base.copy(style = style)) },
                    modifier = modifier,
                )
            }
            if (wide) {
                Row(Modifier.fillMaxSize().padding(top = 22.u, bottom = 22.u), horizontalArrangement = Arrangement.spacedBy(24.u)) {
                    preview(Modifier.weight(1f))
                    panel(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize().padding(top = 22.u, bottom = 22.u), verticalArrangement = Arrangement.spacedBy(22.u)) {
                    preview(Modifier.fillMaxWidth())
                    panel(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }

    leaving?.let { go ->
        AlertDialog(
            onDismissRequest = { leaving = null },
            title = { Text("Leave without saving?") },
            text = { Text("The changes to this style will be lost.") },
            confirmButton = {
                TextButton({
                    leaving = null
                    go()
                }) { Text("Leave") }
            },
            dismissButton = { TextButton({ leaving = null }) { Text("Stay") } },
        )
    }

    if (naming) {
        var label by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save as a style") },
            text = {
                OutlinedTextField(label, { label = it }, singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        naming = false
                        val saved = base.copy(style = style)
                        scope.launch { repository.saveUserPreset(label.trim(), saved) }
                    },
                    enabled = label.isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = { TextButton({ naming = false }) { Text("Cancel") } },
        )
    }

    if (copying) {
        val chosen = remember { mutableStateListOf<String>() }
        AlertDialog(
            onDismissRequest = { copying = false },
            title = { Text("Use on other shelves") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    state.shelves.filter { it.id != shelfId }.forEach { shelf ->
                        ToggleRow(shelf.name, shelf.id in chosen) { on ->
                            if (on) chosen.add(shelf.id) else chosen.remove(shelf.id)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({
                    copying = false
                    val saved = base.copy(style = style)
                    val shelves = chosen.toList()
                    scope.launch { shelves.forEach { repository.setShelfTheme(it, saved) } }
                }) { Text("Apply") }
            },
            dismissButton = { TextButton({ copying = false }) { Text("Cancel") } },
        )
    }
}

/** The page's own parts in the style being edited: its title bar and a widget of real covers. */
@Composable
private fun StylePreview(name: String, style: ShelfStyle, state: LibraryState, isHome: Boolean, modifier: Modifier) {
    val noBooks = remember { BookActions({}, {}, {}, {}) }
    val sample = remember(state.books) {
        (state.recentlyRead + state.books).distinctBy { it.id }.take(4).map { ShelfItem.Single(it) }
    }
    // Sample covers do nothing when tapped.
    CompositionLocalProvider(LocalBookPeek provides null, LocalCoverSelection provides null, LocalSharedScope provides null) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(22.u)) {
            PageTitle(if (isHome) "Home" else name, style)
            Widget(style) {
                SectionPill(if (isHome) "Recently Read" else "A Series", style.section, trailing = "View All") {}
                if (sample.isNotEmpty()) CoverRow(sample, 4, noBooks)
                Row(horizontalArrangement = Arrangement.spacedBy(14.u)) {
                    QuartzButton("More Info", style.button, Modifier.weight(1f), textSize = 40) {}
                    QuartzButton("Continue", style.button, Modifier.weight(1f), textSize = 40) {}
                }
            }
        }
    }
}

/** The choices: a starting style, the background, the title bar, then each color. */
@Composable
private fun StylePanel(
    style: ShelfStyle,
    editing: ColorSlot?,
    onEditing: (ColorSlot?) -> Unit,
    scroll: androidx.compose.foundation.ScrollState,
    isHome: Boolean,
    presets: List<Pair<String, ShelfTheme>>,
    onPreset: (ShelfTheme) -> Unit,
    onChange: (ShelfStyle) -> Unit,
    onSaveAs: () -> Unit,
    onCopy: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier,
) {
    val suggestions = rememberImageColors(style.background.image)
    val shape = RoundedCornerShape(34.u)
    val latest by rememberUpdatedState(style)

    // The editor's own panel keeps its shadow whatever the style's Dropshadow says.
    CompositionLocalProvider(LocalShadows provides true) {
    Column(
        modifier
            .quartzShadow(shape, 10.u)
            .clip(shape)
            .background(Paper),
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(horizontal = 30.u, vertical = 10.u),
        ) {
            Text("Start From", style = qz(44), modifier = Modifier.padding(top = 22.u, bottom = 16.u))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(18.u)) {
                presets.forEach { (label, theme) -> androidx.compose.runtime.key(label) { PresetChip(label, theme.look) { onPreset(theme) } } }
            }
            Spacer(Modifier.height(22.u))
            DottedDivider()

            ColorRows(ColorSlot.Background, style, editing, suggestions, onEditing) { onChange(latest.with(ColorSlot.Background, it)) }
            DottedDivider()
            Text("Background Picture", style = qz(44), modifier = Modifier.padding(top = 26.u, bottom = 16.u))
            PictureStrip(style.background.image) { picked ->
                // A title bar showing the picture follows it, or drops it when there's none.
                val bar = latest.titleBar
                onChange(latest.copy(background = latest.background.copy(image = picked), titleBar = if (bar.image != null) bar.copy(image = picked) else bar))
            }
            AnimatedVisibility(style.background.image != null) {
                Column {
                    LevelRow("Blur", style.background.blur) { onChange(latest.copy(background = latest.background.copy(blur = it))) }
                    DottedDivider()
                    LevelRow("Opacity", style.background.opacity) { onChange(latest.copy(background = latest.background.copy(opacity = it))) }
                }
            }
            DottedDivider()

            ColorRows(ColorSlot.TitleBar, style, editing, suggestions, onEditing) { onChange(latest.with(ColorSlot.TitleBar, it)) }
            DottedDivider()
            ColorRows(ColorSlot.TitleText, style, editing, suggestions, onEditing) { onChange(latest.with(ColorSlot.TitleText, it)) }
            if (style.background.image != null || style.titleBar.image != null) {
                DottedDivider()
                ToggleSettingRow("Title Bar Overlay", style.titleBar.image != null) {
                    val bar = latest.titleBar
                    onChange(
                        latest.copy(
                            titleBar = if (bar.image != null || latest.background.image == null) {
                                bar.copy(image = null)
                            } else {
                                bar.copy(image = latest.background.image, mode = latest.background.mode, tileScale = latest.background.tileScale, blur = Level.More, opacity = Level.Most)
                            },
                        ),
                    )
                }
                AnimatedVisibility(style.titleBar.image != null) {
                    Column {
                        LevelRow("Blur", style.titleBar.blur) { onChange(latest.copy(titleBar = latest.titleBar.copy(blur = it))) }
                        DottedDivider()
                        LevelRow("Opacity", style.titleBar.opacity) { onChange(latest.copy(titleBar = latest.titleBar.copy(opacity = it))) }
                    }
                }
            }
            listOf(
                ColorSlot.Widget,
                ColorSlot.WidgetText,
                ColorSlot.Section,
                ColorSlot.SectionText,
                ColorSlot.Button,
                ColorSlot.ButtonText,
            ).forEach { slot ->
                DottedDivider()
                ColorRows(slot, style, editing, suggestions, onEditing) { onChange(latest.with(slot, it)) }
            }
            DottedDivider()
            ToggleSettingRow("Dropshadow", style.shadows) { onChange(latest.copy(shadows = !latest.shadows)) }
            if (!isHome) {
                DottedDivider()
                ToggleSettingRow("Picture on Home Button", style.buttonImage) { onChange(latest.copy(buttonImage = !latest.buttonImage)) }
            }
            DottedDivider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 26.u),
                horizontalArrangement = Arrangement.spacedBy(16.u),
            ) {
                SmallPill("Save as Style", Modifier.weight(1f), onSaveAs)
                SmallPill("Use on Shelves", Modifier.weight(1f), onCopy)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 26.u),
                horizontalArrangement = Arrangement.spacedBy(16.u),
            ) {
                SmallPill("Export", Modifier.weight(1f), onExport)
                SmallPill("Import", Modifier.weight(1f), onImport)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(20.u),
            horizontalArrangement = Arrangement.spacedBy(16.u),
        ) {
            QuartzButton("Cancel", PillLook(0xFFE6E6E6, 0xFF000000), Modifier.weight(1f), onClick = onCancel)
            QuartzButton("Save", PillLook(0xFF000000, 0xFFFFFFFF), Modifier.weight(1f), onClick = onSave)
        }
    }
    }
}

/** A color's row with its swatch, and the color editor under it while it's open. */
@Composable
private fun ColorRows(
    slot: ColorSlot,
    style: ShelfStyle,
    editing: ColorSlot?,
    suggestions: List<Color>,
    onEditing: (ColorSlot?) -> Unit,
    onColor: (Long) -> Unit,
) {
    val color = Color(style.color(slot))
    SettingRow(slot.label) {
        Swatch(color) { onEditing(if (editing == slot) null else slot) }
    }
    AnimatedVisibility(editing == slot) {
        ColorEditor(color, suggestions) { onColor(it.toArgb().toLong() and 0xFFFFFFFFL) }
    }
}

@Composable
private fun SettingRow(label: String, control: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 22.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = qz(44), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        control()
    }
}

/** A switch row: the whole row turns it on and off, and says which it is. */
@Composable
private fun ToggleSettingRow(label: String, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = on, role = Role.Switch, onValueChange = { onToggle() })
            .padding(vertical = 22.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = qz(44), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        QuartzToggle(on)
    }
}

@Composable
private fun LevelRow(label: String, value: Level, onChange: (Level) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 22.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = qz(44), modifier = Modifier.weight(1f), maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(14.u)) {
            Level.entries.forEach { level -> ChoicePill(level.label, value == level) { onChange(level) } }
        }
    }
}

/** A small rounded choice: black when picked, outlined when not. */
@Composable
private fun ChoicePill(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(30.u)
    Box(
        Modifier
            .height(60.u)
            .clip(shape)
            .background(if (selected) Ink else Paper)
            .border(4.u, Ink, shape)
            .bounceClick(pressedScale = 0.88f, label = label, onClick = onClick)
            .padding(horizontal = 20.u),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = qz(30, FontWeight.Bold, if (selected) Paper else Ink), maxLines = 1)
    }
}

@Composable
private fun SmallPill(label: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(34.u)
    Box(
        modifier
            .height(68.u)
            .clip(shape)
            .border(4.u, Ink, shape)
            .bounceClick(pressedScale = 0.92f, label = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = qz(34, FontWeight.Bold), maxLines = 1)
    }
}

/** A style to start from, shown as its thumbnail. */
@Composable
private fun PresetChip(label: String, style: ShelfStyle, onClick: () -> Unit) {
    Column(
        Modifier
            .width(170.u)
            .bounceClick(label = "Start from $label", onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StyleThumbnail(style, Modifier.fillMaxWidth().height(200.u))
        Text(label, style = qz(30, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.u))
    }
}

/** A tiny page in a style: its background, the black header, its title bar and a widget. */
@Composable
fun StyleThumbnail(style: ShelfStyle, modifier: Modifier, selected: Boolean = false) {
    SurfaceBox(
        style.background,
        RoundedCornerShape(24.u),
        modifier.border(if (selected) 8.u else 3.u, if (selected) Color(0xFF4C8DFF) else Ink, RoundedCornerShape(24.u)),
        thumbnail = true,
    ) {
        Column(Modifier.fillMaxSize().padding(14.u), verticalArrangement = Arrangement.spacedBy(10.u)) {
            Box(Modifier.fillMaxWidth().height(24.u).background(Ink, RoundedCornerShape(12.u)))
            SurfaceBox(style.titleBar, RoundedCornerShape(12.u), Modifier.fillMaxWidth().height(30.u), thumbnail = true)
            Box(Modifier.fillMaxWidth().weight(1f).background(Color(style.widget), RoundedCornerShape(14.u))) {
                Box(
                    Modifier
                        .padding(8.u)
                        .fillMaxWidth()
                        .height(18.u)
                        .background(Color(style.section.fill), RoundedCornerShape(9.u)),
                )
            }
        }
    }
}

/** No picture, the built-in ones, the ones brought in, and a button to bring in another. */
@Composable
private fun PictureStrip(selected: String?, onPick: (String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imported by remember { mutableIntStateOf(0) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val name = withContext(Dispatchers.IO) { runCatching { ThemeFiles.importImage(context, uri) }.getOrNull() }
                if (name == null) {
                    Toast.makeText(context, "Couldn't use that picture", Toast.LENGTH_SHORT).show()
                } else {
                    imported++
                    onPick(name)
                }
            }
        }
    }
    val names by produceState(ThemeImages.builtIn.map { it.first }, imported) {
        value = withContext(Dispatchers.IO) { ThemeImages.builtIn.map { it.first } + ThemeFiles.images() }
    }
    val shape = RoundedCornerShape(20.u)
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(bottom = 22.u),
        horizontalArrangement = Arrangement.spacedBy(16.u),
    ) {
        Box(
            Modifier
                .size(130.u, 170.u)
                .clip(shape)
                .background(Paper)
                .border(if (selected == null) 7.u else 3.u, Ink, shape)
                .bounceClick(label = "No picture") { onPick(null) },
            contentAlignment = Alignment.Center,
        ) {
            Text("None", style = qz(30))
        }
        names.forEach { name -> androidx.compose.runtime.key(name) {
            val image by rememberThemeImage(name, thumbnail = true)
            Box(
                Modifier
                    .size(130.u, 170.u)
                    .clip(shape)
                    .background(Color(0xFFDDDDDD))
                    .border(if (name == selected) 7.u else 3.u, Ink, shape)
                    .bounceClick(label = "Picture") { onPick(name) },
            ) {
                image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
        } }
        Box(
            Modifier
                .size(130.u, 170.u)
                .clip(shape)
                .background(Ink)
                .bounceClick(label = "Choose a picture") { pick.launch(arrayOf("image/*")) },
            contentAlignment = Alignment.Center,
        ) {
            Text("+", style = qz(70, FontWeight.Bold, Paper))
        }
    }
}

@Composable
private fun Swatch(color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .size(200.u, 68.u)
            .clip(CircleShape)
            .background(color)
            .border(4.u, Ink, CircleShape)
            .bounceClick(onClick = onClick)
            .semantics { contentDescription = "Change color" },
    )
}

/** The line of dots between rows, from Quartz Lore. */
@Composable
private fun DottedDivider() {
    val scale = LocalScale.current
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(5.u),
    ) {
        val r = 2.4f * scale * density
        val step = 24.6f * scale * density
        val count = ((size.width - 2 * r) / step).toInt()
        if (count <= 0) return@Canvas
        val spread = (size.width - 2 * r) / count
        for (i in 0..count) drawCircle(Ink, r, Offset(r + i * spread, size.height / 2))
    }
}

/**
 * Colors from the background picture for the suggestions under the color editor, so a style's
 * colors can match its picture. Without a picture, a few plain ones.
 */
@Composable
private fun rememberImageColors(image: String?): List<Color> {
    val picture by rememberThemeImage(image, thumbnail = true)
    val colors by produceState(PLAIN, picture) {
        val bitmap = picture?.asAndroidBitmap() ?: run {
            value = PLAIN
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            runCatching {
                val swatches = Palette.from(bitmap).maximumColorCount(16).generate().swatches.sortedByDescending { it.population }
                // The picture's own colors, then a lighter and a darker version of its main one.
                val own = swatches.map { Color(it.rgb) }
                val main = swatches.firstOrNull()?.hsl
                val shades = main?.let { hsl ->
                    listOf(0.9f, 0.18f).map { light -> Color(ColorUtils.HSLToColor(floatArrayOf(hsl[0], hsl[1], light))) }
                }.orEmpty()
                (own + shades + listOf(Ink, Paper)).distinct().take(10)
            }.getOrDefault(PLAIN)
        }
    }
    return colors
}

private val PLAIN = listOf(Ink, Paper, Color(0xFFE6E6E6), Color(0xFF3A3A3A), Color(0xFFDDB43B), Color(0xFF7B2D94), Color(0xFF1565C0), Color(0xFF8B1A1A))

/** Hue, saturation and lightness bars, then the suggested colors. From Quartz Lore. */
@Composable
private fun ColorEditor(color: Color, suggestions: List<Color>, onChange: (Color) -> Unit) {
    val hsl = remember(color) { FloatArray(3).also { ColorUtils.colorToHSL(color.toArgb(), it) } }
    // Gray colors have no hue of their own: keep the last one instead of jumping to red.
    val lastHue = remember { floatArrayOf(hsl[0]) }
    if (hsl[1] > 0.02f) lastHue[0] = hsl[0]
    val hue = lastHue[0]
    fun make(h: Float, s: Float, l: Float) = Color(ColorUtils.HSLToColor(floatArrayOf(h, s, l)))

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.u, bottom = 26.u),
        verticalArrangement = Arrangement.spacedBy(26.u),
    ) {
        if (suggestions.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(18.u),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Picture:", style = qz(32))
                suggestions.forEach { c ->
                    Box(
                        Modifier
                            .size(66.u)
                            .clip(CircleShape)
                            .background(c)
                            .border(4.u, Ink, CircleShape)
                            .bounceClick(pressedScale = 0.8f, label = "Use this color") { onChange(c) },
                    )
                }
            }
        }
        GradientBar(
            value = hue / 360f,
            colors = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { make(it, 1f, 0.5f) },
            thumb = make(hue, 1f, 0.5f),
            label = "Hue",
        ) { onChange(make(it * 360f, hsl[1].coerceAtLeast(0.05f), hsl[2].coerceIn(0.05f, 0.95f))) }
        GradientBar(
            value = hsl[1],
            colors = listOf(make(hue, 0f, hsl[2]), make(hue, 1f, hsl[2])),
            thumb = color,
            label = "Saturation",
        ) { onChange(make(hue, it, hsl[2].coerceIn(0.05f, 0.95f))) }
        GradientBar(
            value = hsl[2],
            colors = listOf(Color.Black, make(hue, hsl[1], 0.5f), Color.White),
            thumb = color,
            label = "Lightness",
        ) { onChange(make(hue, hsl[1], it)) }
    }
}

@Composable
private fun GradientBar(value: Float, colors: List<Color>, thumb: Color, label: String, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val border = 4.u
    val thumbSize = 62.u
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(thumbSize)
            .padding(horizontal = thumbSize / 2)
            .semantics { contentDescription = label }
            .pointerInput(Unit) { detectTapGestures { change((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { c, _ ->
                    c.consume()
                    change((c.position.x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        val h = size.height * 0.62f
        val top = (size.height - h) / 2
        drawRoundRect(Brush.horizontalGradient(colors), Offset(0f, top), Size(size.width, h), CornerRadius(h / 2))
        drawRoundRect(Ink, Offset(0f, top), Size(size.width, h), CornerRadius(h / 2), style = Stroke(border.toPx()))
        val cx = size.width * value.coerceIn(0f, 1f)
        val r = size.height / 2
        drawCircle(thumb, r, Offset(cx, size.height / 2))
        drawCircle(Ink, r - border.toPx() / 2, Offset(cx, size.height / 2), style = Stroke(border.toPx()))
        drawCircle(Paper, r - border.toPx() * 1.5f, Offset(cx, size.height / 2), style = Stroke(border.toPx() * 0.6f))
    }
}

/** A tiny page, so a style can be chosen by how it looks. */
@Composable
fun StyleTile(
    name: String,
    style: ShelfTheme,
    selected: Boolean = false,
    modifier: Modifier,
    onPick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StyleThumbnail(
            style.look,
            Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(14.dp))
                .bounceClick(label = name, onClick = onPick),
            selected = selected,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (onDelete != null) TextButton(onDelete) { Text("Delete") }
        }
    }
}
