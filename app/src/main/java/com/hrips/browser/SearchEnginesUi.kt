@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import android.content.ClipboardManager
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Открывает «Настройки → Поиск» из меню выбора. */
internal val LocalEngineSettings = staticCompositionLocalOf<(() -> Unit)?> { null }

// ---- Меню выбора в строке поиска ----

@Composable
fun EnginePicker(current: SearchEngine, glass: Boolean, bar: Dp = HripsLayout.BarHeight, onPick: (SearchEngine) -> Unit) {
    val chip = HripsLayout.chip(bar)
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val rotation = animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
        label = "chevron",
    )
    Box {
        // Со стеклом: лёгкий налёт чернил и тонкая кромка. Без стекла: сплошная заливка цветом темы, без кромки
        // и просвечивания. Открытое меню подсвечивает капсулу сильнее.
        val ink = LocalContentColor.current
        val solid = cs.surfaceContainerHigh
        val fill by animateColorAsState(
            when {
                glass -> ink.copy(alpha = if (open) 0.16f else 0.08f)
                else -> ink.copy(alpha = if (open) 0.18f else 0.10f).compositeOver(solid)
            },
            label = "engineChip",
        )
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
            Surface(
                onClick = { open = true },
                shape = CircleShape,
                color = fill,
                contentColor = ink,
                border = if (glass) BorderStroke(1.dp, ink.copy(alpha = 0.10f)) else null,
                modifier = Modifier.height(chip),
            ) {
                Row(Modifier.padding(start = 4.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    EngineLogo(current, chip - 8.dp)
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        HripsIcons.ChevronDown,
                        "Поисковая система",
                        Modifier.size(18.dp).graphicsLayer { rotationZ = rotation.value },
                        tint = ink.copy(alpha = 0.72f),
                    )
                }
            }
        }
        HripsDropdown(expanded = open, onDismissRequest = { open = false }) {
            EngineMenu(current, onPick = { open = false; onPick(it) }, onClose = { open = false })
        }
    }
}

/** Один список: значок, имя и отметка у выбранного. Выбор здесь не меняет основной поиск. */
@Composable
private fun EngineMenu(current: SearchEngine, onPick: (SearchEngine) -> Unit, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val settings = LocalEngineSettings.current
    Column(Modifier.width(272.dp).padding(horizontal = 8.dp)) {
        Text(
            "Искать в", Modifier.padding(start = 12.dp, top = 4.dp, bottom = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmall, color = cs.onSurfaceVariant,
        )
        SearchEngines.all.forEach { e -> key(e.id) { EngineMenuRow(e, e.id == current.id) { onPick(e) } } }
        if (settings != null) {
            Spacer(Modifier.height(8.dp))
            MenuIsland { ActionLine(HripsIcons.Settings, "Настроить поиск", submenu = true) { onClose(); settings() } }
        }
    }
}

@Composable
private fun EngineMenuRow(e: SearchEngine, chosen: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ink = if (chosen) cs.onSecondaryContainer else cs.onSurface
    Row(
        Modifier.fillMaxWidth().clip(HripsShapes.S).background(if (chosen) cs.secondaryContainer else Color.Transparent)
            .menuRow(onPick = onClick)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 52.dp).padding(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        EngineLogo(e, 32.dp)
        Text(
            e.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = ink,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (chosen) Icon(HripsIcons.Check, null, Modifier.size(20.dp), tint = ink)
    }
}

@Composable
fun EngineLogo(e: SearchEngine, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        Favicon("https://${e.host}", size, fill = true) {
            Box(Modifier.size(size).background(Color(e.color)), contentAlignment = Alignment.Center) {
                // Имя может начинаться с эмодзи: первая буква берётся целиком, а не половиной пары.
                val letter = if (e.name.isEmpty()) "?" else e.name.substring(0, e.name.offsetByCodePoints(0, 1)).uppercase()
                Text(letter, color = Color.White, fontSize = with(LocalDensity.current) { (size * 0.5f).toSp() }, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---- Настройки → Поиск ----

@Composable
internal fun SearchPage(store: Store, onBack: () -> Unit) {
    var shelf by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val engines = SearchEngines.all
    val current = SearchEngines.current
    PageScaffold("Поиск", onBack) {
        SectionTitle("Поисковая система")
        GroupOf(engines) { e, s ->
            key(e.id) {
                EngineRow(
                    e, chosen = current.id == e.id, shape = s, last = engines.size == 1,
                    onPick = { store.setSearchEngine(e) }, onEdit = { editing = e.id }, onRemove = { removeEngine(store, e) },
                )
            }
        }
        if (!ImageSearch.supports(current)) {
            Callout("«${current.name}»: поиска по фото нет, картинки откроются в Google Lens", Modifier.padding(top = 12.dp), icon = HripsIcons.ImageSearch)
        }

        SectionTitle("Добавить")
        Group(
            { s -> AddRow(HripsIcons.Add, "Готовые поиски", "YouTube, Википедия, Ozon и другие", s) { shelf = true } },
            { s -> AddRow(HripsIcons.Link, "Свой поиск", "С любого сайта, покажем по шагам", s) { adding = true } },
        )

        SectionTitle("Ввод")
        Group(
            { s ->
                PanelSwitch(
                    "Подсказки при вводе",
                    if (current.suggest.isEmpty()) "У «${current.name}» своих подсказок нет. У остальных вводимый текст отправляется выбранному поиску"
                    else "Вводимый текст отправляется выбранной поисковой системе",
                    store.suggestionsOn, { store.updateSuggestions(it) },
                    shape = s,
                )
            },
            { s ->
                PanelItem(
                    "Очистить историю поиска",
                    subtitle = if (store.searches.isEmpty()) "Пока пусто" else "Запросов: ${store.searches.size}",
                    enabled = store.searches.isNotEmpty(),
                    onClick = { confirmClear = true },
                    shape = s,
                )
            },
        )
    }
    if (shelf) ShelfSheet(store) { shelf = false }
    if (adding) EngineSheet(store, null) { adding = false }
    editing?.let { id -> SearchEngines.byId(id)?.takeIf { it.custom }?.let { e -> EngineSheet(store, e) { editing = null } } }
    if (confirmClear) ClearSearchesDialog(store) { confirmClear = false }
}

/** Одно подтверждение для настроек и строки поиска: очистку запросов отменить нельзя. */
@Composable
internal fun ClearSearchesDialog(store: Store, onDismiss: () -> Unit) {
    HripsDialog(
        icon = HripsIcons.Trash,
        onDismissRequest = onDismiss,
        title = { Text("Очистить историю поиска?") },
        text = { Text("Сохранённых запросов: ${store.searches.size}. Вернуть их будет нельзя. История посещений останется.") },
        confirmButton = {
            HripsTextButton(onClick = {
                onDismiss()
                store.clearSearches()
                Notices.show("История поиска очищена")
            }) { Text("Очистить") }
        },
        dismissButton = { HripsTextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

private fun removeEngine(store: Store, e: SearchEngine) {
    val undo = store.removeEngine(e)
    if (undo == null) Notices.show("Нужен хотя бы один поиск")
    else Notices.show("Удалено: ${e.name}", "Отменить", undo)
}

@Composable
private fun EngineRow(
    e: SearchEngine, chosen: Boolean, shape: Shape, last: Boolean,
    onPick: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val ink = if (chosen) cs.onSecondaryContainer else cs.onSurface
    val muted = if (chosen) ink.copy(alpha = 0.8f) else cs.onSurfaceVariant
    PressSurface(
        onClick = onPick, corners = shape.asCorners(), color = if (chosen) cs.secondaryContainer else cs.surfaceContainerHigh, contentColor = ink, grow = 0.dp,
        modifier = Modifier.fillMaxWidth().semantics { role = Role.RadioButton; selected = chosen },
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            EngineLogo(e, 40.dp)
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(e.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    e.host.removePrefix("www.") + if (e.custom) " · свой" else "",
                    style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (chosen) Box(Modifier.size(24.dp).background(cs.primary, CircleShape), contentAlignment = Alignment.Center) {
                Icon(HripsIcons.Check, null, Modifier.size(16.dp), tint = cs.onPrimary)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(HripsIcons.More, "Действия: ${e.name}", tint = muted) }
                HripsDropdown(expanded = menu, onDismissRequest = { menu = false }) {
                    Column(Modifier.width(232.dp).padding(horizontal = 8.dp)) {
                        MenuIsland {
                            if (!chosen) ActionLine(HripsIcons.Check, "Сделать основным") { menu = false; onPick() }
                            if (e.custom) ActionLine(HripsIcons.Pencil, "Изменить") { menu = false; onEdit() }
                            ActionLine(HripsIcons.Trash, "Удалить", enabled = !last, danger = true) { menu = false; onRemove() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddRow(icon: ImageVector, title: String, note: String, shape: Shape, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    PressSurface(
        onClick = onClick, corners = shape.asCorners(), color = cs.surfaceContainerHigh, contentColor = cs.onSurface, grow = 0.dp,
        modifier = Modifier.fillMaxWidth().jumpTarget(title, shape),
    ) {
        RowBody(
            title, note,
            leading = {
                Box(Modifier.size(40.dp).background(cs.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(22.dp), tint = cs.onPrimaryContainer)
                }
            },
            trailing = { Icon(HripsIcons.ChevronForward.variant(1.8f, 12f / 13f), null, tint = cs.onSurfaceVariant) },
        )
    }
}

// ---- Готовые ----

private val shelves = listOf(
    "Видео" to listOf("YouTube", "Rutube"),
    "Знания и код" to listOf("Википедия", "GitHub"),
    "Покупки" to listOf("Маркет", "Ozon", "Wildberries"),
    "Поисковики" to listOf("Brave", "Startpage"),
)

/** Готовые поиски по темам. Лист не закрывается после нажатия: можно отметить несколько сразу, повторное нажатие убирает. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShelfSheet(store: Store, onDismiss: () -> Unit) {
    // Удалённые базовые возвращаются отсюда же. Список снимается один раз, чтобы строка не пропадала из-под пальца.
    val removed = remember { SearchEngines.standard.filter { SearchEngines.byId(it.id) == null } }
    EngineSheetFrame("Готовые поиски", "Нажмите, чтобы добавить или убрать", onDismiss) {
        shelves.forEach { (title, ids) ->
            val items = (if (title == "Поисковики") removed else emptyList()) + ids.mapNotNull(SearchEngines::ready)
            SectionTitle(title)
            GroupOf(items) { e, s -> key(e.id) { ShelfRow(store, e, s) } }
        }
    }
}

@Composable
private fun ShelfRow(store: Store, e: SearchEngine, shape: Shape) {
    val cs = MaterialTheme.colorScheme
    val added = SearchEngines.byId(e.id) != null
    PressSurface(
        onClick = { if (!added) store.addEngine(e) else if (store.removeEngine(e) == null) Notices.show("Нужен хотя бы один поиск") },
        corners = shape.asCorners(), color = cs.surfaceContainerHigh, contentColor = cs.onSurface, grow = 0.dp,
        modifier = Modifier.fillMaxWidth().semantics {
            role = Role.Checkbox
            toggleableState = ToggleableState(added)
            stateDescription = if (added) "Добавлено" else "Не добавлено"
        },
    ) {
        RowBody(
            e.name, e.host.removePrefix("www."),
            leading = { EngineLogo(e, 40.dp) },
            trailing = {
                Crossfade(added, label = "shelfMark") { on ->
                    Box(Modifier.size(32.dp).background(if (on) cs.primary else cs.primary.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(if (on) HripsIcons.Check else HripsIcons.Add, null, Modifier.size(18.dp), tint = if (on) cs.onPrimary else cs.primary)
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EngineSheetFrame(title: String, note: String?, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    HripsSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            Text(title, Modifier.padding(horizontal = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (note != null) {
                Text(note, Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

// ---- Свой поиск ----

/** Новый поиск ([edit] = null) или правка своего. Поля стоят внутри инструкции: каждый шаг выполняется там, где описан. */
@Composable
private fun EngineSheet(store: Store, edit: SearchEngine?, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var name by rememberSaveable { mutableStateOf(edit?.name.orEmpty()) }
    var address by rememberSaveable { mutableStateOf(edit?.template.orEmpty()) }
    val check = remember(address) { checkTemplate(address) }
    val ready = check as? TemplateCheck.Ready
    val twin = ready?.let { r -> SearchEngines.all.firstOrNull { it.template == r.template && it.id != edit?.id } }
    val error = when {
        address.isBlank() -> null
        check is TemplateCheck.Wrong -> check.reason
        twin != null -> "Такой поиск уже есть: ${twin.name}"
        else -> null
    }
    val canSave = ready != null && twin == null
    fun save() {
        if (ready == null || twin != null) return
        val title = name.trim().ifEmpty { nameFromHost(ready.host) }
        if (edit == null) {
            val mine = store.addEngine(title, ready.template)
            Notices.show("Добавлено: $title", "Сделать основным") { SearchEngines.byId(mine.id)?.let(store::setSearchEngine) }
        } else store.editEngine(edit, title, ready.template)
        onDismiss()
    }
    val addressField: @Composable () -> Unit = {
        AddressField(address, error) { address = it.take(2100) }
        Reveal(canSave) {
            Column(Modifier.padding(top = 8.dp)) {
                ready?.let { AddressSample(it.template.substringBefore(QUERY_SLOT), "ваш запрос", it.template.substringAfter(QUERY_SLOT).replace(QUERY_SLOT, "…")) }
            }
        }
    }
    val nameField: @Composable () -> Unit = {
        HripsField(
            name, { name = it.take(ENGINE_NAME_MAX) },
            label = { Text("Название") },
            placeholder = { Text(ready?.let { nameFromHost(it.host) } ?: "Например, Рецепты") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
    }
    EngineSheetFrame(if (edit == null) "Свой поиск" else "Изменить поиск", if (edit == null) "Подойдёт почти любой сайт, где есть строка поиска" else null, onDismiss) {
        Spacer(Modifier.height(20.dp))
        if (edit == null) {
            Step(1, "Найдите что-нибудь на нужном сайте", "Любое слово, например «борщ»", done = canSave)
            Step(2, "Скопируйте адрес результатов", "В нём видно слово, которое вы искали", done = canSave) {
                AddressSample("https://site.ru/search?q=", "борщ", "")
            }
            Step(3, "Вставьте его сюда", "На место слова встанет ваш запрос", done = canSave, content = addressField)
            Step(4, "Назовите", null, done = canSave && name.isNotBlank(), last = true, content = nameField)
            Trouble()
        } else {
            addressField()
            Spacer(Modifier.height(12.dp))
            nameField()
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = ::save, enabled = canSave, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text(if (edit == null) "Добавить" else "Сохранить", style = MaterialTheme.typography.titleMedium)
        }
        if (edit != null && SearchEngines.all.size > 1) {
            HripsTextButton(
                onClick = { onDismiss(); removeEngine(store, edit) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(48.dp),
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = destructiveInk(cs)),
            ) { Text("Удалить") }
        }
    }
}

@Composable
private fun AddressField(address: String, error: String?, onChange: (String) -> Unit) {
    val context = LocalContext.current
    HripsField(
        address, onChange,
        label = { Text("Адрес") },
        singleLine = true, isError = error != null,
        supportingText = error?.let { { Text(it) } },
        trailingIcon = {
            if (address.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(HripsIcons.Close, "Стереть адрес", Modifier.size(20.dp)) }
            else HripsTextButton(
                onClick = {
                    val text = runCatching {
                        context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                    }.getOrNull().orEmpty()
                    if (text.isEmpty()) Notices.show("Буфер обмена пуст") else onChange(text)
                },
                modifier = Modifier.padding(end = 6.dp),
            ) { Text("Вставить") }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
    )
}

/** Шаг инструкции: номер в кружке, линия к следующему шагу и, если нужно, поле или пример под текстом. */
@Composable
private fun Step(number: Int, title: String, note: String?, done: Boolean = false, last: Boolean = false, content: (@Composable () -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val line = cs.outlineVariant
    val disc by animateColorAsState(if (done) cs.primary else cs.primaryContainer, label = "stepDisc")
    val ink by animateColorAsState(if (done) cs.onPrimary else cs.onPrimaryContainer, label = "stepInk")
    Row(
        Modifier.fillMaxWidth().drawBehind {
            if (last) return@drawBehind
            val x = 22.dp.toPx()
            drawLine(line, Offset(x, 34.dp.toPx()), Offset(x, size.height - 6.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
        }.padding(start = 8.dp, bottom = if (last) 0.dp else 20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(28.dp).background(disc, CircleShape), contentAlignment = Alignment.Center) {
            if (done) Icon(HripsIcons.Check, null, Modifier.size(16.dp), tint = ink)
            else Text("$number", style = MaterialTheme.typography.labelLarge, color = ink)
        }
        Column(Modifier.weight(1f).padding(top = 2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (note != null) Text(note, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            if (content != null) {
                Spacer(Modifier.height(10.dp))
                content()
            }
        }
    }
}

/** Адрес, в котором место запроса выделено: так видно, что именно будет подставляться. */
@Composable
private fun AddressSample(before: String, slot: String, after: String) {
    val cs = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyMedium
    Row(
        Modifier.fillMaxWidth().clip(HripsShapes.S).background(cs.onSurface.copy(alpha = 0.05f)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(HripsIcons.Globe, null, Modifier.size(18.dp), tint = cs.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(
            before.substringAfter("://").removePrefix("www."), Modifier.weight(1f, fill = false),
            style = style, color = cs.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.MiddleEllipsis,
        )
        Text(
            slot, Modifier.padding(horizontal = 3.dp).background(cs.primary, CircleShape).padding(horizontal = 9.dp, vertical = 2.dp),
            style = style, fontWeight = FontWeight.Medium, color = cs.onPrimary, maxLines = 1, softWrap = false,
        )
        if (after.isNotEmpty()) {
            Text(after, Modifier.weight(0.4f, fill = false), style = style, color = cs.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Два случая, когда вставить адрес мало. Свёрнуты, чтобы не мешать тем, у кого всё получилось. */
@Composable
private fun Trouble() {
    val cs = MaterialTheme.colorScheme
    var open by rememberSaveable { mutableStateOf(false) }
    val turn = animateFloatAsState(if (open) 180f else 0f, MaterialTheme.motionScheme.fastSpatialSpec<Float>(), label = "trouble")
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).clip(HripsShapes.M).background(cs.surfaceContainerHigh)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }
                .semantics { stateDescription = if (open) "Развёрнуто" else "Свёрнуто" }
                .heightIn(min = 52.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(HripsIcons.Info, null, Modifier.size(20.dp), tint = cs.onSurfaceVariant)
            Text("Не получается?", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Icon(HripsIcons.ChevronDown, null, Modifier.size(20.dp).graphicsLayer { rotationZ = turn.value }, tint = cs.onSurfaceVariant)
        }
        Reveal(open) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Tip("Место для запроса не нашлось", "Замените слово в адресе на $QUERY_SLOT. Было site.ru/find/борщ, станет site.ru/find/$QUERY_SLOT")
                Tip("В адресе нет слова, которое вы искали", "Такой сайт не передаёт запрос через адрес, добавить его не выйдет")
            }
        }
    }
}

@Composable
private fun Tip(title: String, text: String) {
    Column {
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(text, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
