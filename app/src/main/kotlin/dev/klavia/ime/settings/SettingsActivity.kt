package dev.klavia.ime.settings

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import dev.klavia.core.model.HapticStrength
import dev.klavia.core.model.KeyboardHeightPreset
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KlaviaSettings
import dev.klavia.core.model.ThemeMode
import dev.klavia.core.model.ThemePalette
import dev.klavia.ime.data.DirectBootStorageGateway
import dev.klavia.ime.data.KlaviaDatabase
import dev.klavia.ime.data.PreferencesRepository
import dev.klavia.ime.data.RoomPersonalStore
import dev.klavia.ime.data.UserWordRecord
import dev.klavia.ime.ui.theme.KlaviaColorSchemes
import dev.klavia.ime.ui.theme.KlaviaExpressiveTheme
import kotlinx.coroutines.launch

class SettingsActivity : ComponentActivity() {

    private lateinit var prefsRepository: PreferencesRepository
    private lateinit var storageGateway: DirectBootStorageGateway

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        prefsRepository = PreferencesRepository(this, lifecycleScope)
        val userManager = getSystemService(UserManager::class.java)
        storageGateway = DirectBootStorageGateway(
            isUserUnlockedProvider = { userManager?.isUserUnlocked != false },
            storeFactory = { RoomPersonalStore(KlaviaDatabase.create(applicationContext)) },
        )

        setContent {
            val settings by prefsRepository.settings.collectAsState()
            KlaviaExpressiveTheme(
                palette = settings.palette,
                themeMode = settings.themeMode,
                useDynamicColor = settings.useDynamicColor,
                incognito = false,
            ) {
                KlaviaSettingsScreen(
                    settings = settings,
                    storageGateway = storageGateway,
                    onUpdateSettings = { transform ->
                        lifecycleScope.launch { prefsRepository.update(transform) }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun KlaviaSettingsScreen(
    settings: KlaviaSettings,
    storageGateway: DirectBootStorageGateway,
    onUpdateSettings: ((KlaviaSettings) -> KlaviaSettings) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var imeEnabled by remember { mutableStateOf(isKlaviaEnabled(context)) }
    var imeSelected by remember { mutableStateOf(isKlaviaSelected(context)) }
    var sandboxText by remember { mutableStateOf("") }
    var userWords by remember { mutableStateOf<List<UserWordRecord>>(emptyList()) }
    var showUserWords by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                imeEnabled = isKlaviaEnabled(context)
                imeSelected = isKlaviaSelected(context)
                scope.launch { userWords = storageGateway.getAllUserWords() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        userWords = storageGateway.getAllUserWords()
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = {
                    Text(
                        text = "Klavia",
                        style = MaterialTheme.typography.headlineMediumEmphasized,
                    )
                },
                subtitle = {
                    Text(
                        text = "Material 3 Expressive · 100% оффлайн",
                        style = MaterialTheme.typography.labelLarge,
                    )
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Setup status card + Live sandbox
            item(key = "setup") {
                SetupAndSandboxCard(
                    imeEnabled = imeEnabled,
                    imeSelected = imeSelected,
                    sandboxText = sandboxText,
                    onSandboxChange = { sandboxText = it },
                    onOpenImeSettings = {
                        context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                    },
                    onShowImePicker = {
                        context.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
                    },
                )
            }

            // 2. Appearance & Material 3 Expressive
            item(key = "appearance") {
                SettingsSectionCard(title = "Внешний вид · Material 3 Expressive") {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SettingsToggleRow(
                            title = "Dynamic Color (цвета обоев)",
                            subtitle = "Автоматическая M3-палитра системы",
                            checked = settings.useDynamicColor,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(useDynamicColor = v) } },
                        )
                        SectionDivider()
                    }

                    Text(
                        text = "Палитра",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                    )
                    PalettePickerRow(
                        selected = settings.palette,
                        dynamicActive = settings.useDynamicColor,
                        onSelect = { pal ->
                            onUpdateSettings { it.copy(useDynamicColor = false, palette = pal) }
                        },
                    )

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Тема",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    ConnectedChoiceRow(
                        options = ThemeMode.entries,
                        selected = settings.themeMode,
                        labelOf = { it.displayNameRu },
                        onSelect = { mode -> onUpdateSettings { it.copy(themeMode = mode) } },
                    )

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Высота клавиатуры",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    ConnectedChoiceRow(
                        options = KeyboardHeightPreset.entries,
                        selected = settings.heightPreset,
                        labelOf = { it.displayNameRu },
                        onSelect = { h -> onUpdateSettings { it.copy(heightPreset = h) } },
                    )

                    Spacer(Modifier.height(8.dp))
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Границы клавиш",
                        subtitle = "Тонкая обводка outlineVariant (1dp)",
                        checked = settings.showKeyBorders,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showKeyBorders = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Отдельный ряд цифр",
                        subtitle = "Постоянная строка 1–0 над буквами",
                        checked = settings.showNumberRow,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showNumberRow = v) } },
                    )
                }
            }

            // 3. Languages & Typing
            item(key = "languages") {
                SettingsSectionCard(title = "Языки и набор") {
                    KeyboardLanguage.entries.forEachIndexed { idx, lang ->
                        if (idx > 0) SectionDivider()
                        val enabled = lang in settings.enabledLanguages
                        SettingsToggleRow(
                            title = lang.displayName,
                            subtitle = if (lang == KeyboardLanguage.RU) "ЙЦУКЕН · словарь 65 тыс. слов" else "QWERTY · словарь 55 тыс. слов",
                            checked = enabled,
                            onCheckedChange = { checked ->
                                onUpdateSettings { cur ->
                                    val next = if (checked) {
                                        (cur.enabledLanguages + lang).distinct()
                                    } else {
                                        (cur.enabledLanguages - lang).ifEmpty { listOf(lang) }
                                    }
                                    cur.copy(
                                        enabledLanguages = next,
                                        activeLanguage = if (cur.activeLanguage in next) cur.activeLanguage else next.first(),
                                    )
                                }
                            },
                        )
                    }
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Автозаглавная буква",
                        subtitle = "В начале предложения и пустого поля",
                        checked = settings.autoCapitalize,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(autoCapitalize = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Точка по двойному пробелу",
                        subtitle = "Быстрое завершение предложения",
                        checked = settings.doubleSpacePeriod,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(doubleSpacePeriod = v) } },
                    )
                    SectionDivider()
                    Text(
                        text = "Тактильный отклик (вибро)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                    )
                    ConnectedChoiceRow(
                        options = HapticStrength.entries,
                        selected = settings.hapticStrength,
                        labelOf = { it.displayNameRu },
                        onSelect = { h -> onUpdateSettings { it.copy(hapticStrength = h) } },
                    )
                    Spacer(Modifier.height(6.dp))
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Звук нажатия клавиш",
                        subtitle = "Системный клик при вводе",
                        checked = settings.soundOnKeypress,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(soundOnKeypress = v) } },
                    )
                }
            }

            // 4. T9, Suggestions & Gestures
            item(key = "t9_gestures") {
                SettingsSectionCard(title = "Т9, подсказки и жесты") {
                    SettingsToggleRow(
                        title = "Полоса подсказок",
                        subtitle = "Если выключить, сверху останется панель эмблем",
                        checked = settings.showSuggestions,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showSuggestions = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Автоисправление опечаток",
                        subtitle = "С учётом соседних клавиш и е/ё; 1 тап Backspace откатывает",
                        checked = settings.autoCorrect,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(autoCorrect = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Предсказание следующего слова",
                        subtitle = "По оффлайн-биграммам и личному словарю",
                        checked = settings.nextWordPrediction,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(nextWordPrediction = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Скрывать нецензурные слова",
                        subtitle = "Не предлагать в автоподсказках и свайпе",
                        checked = settings.hideOffensiveWords,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(hideOffensiveWords = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Свайп-набор (Glide typing)",
                        subtitle = "Непрерывный ввод проведением по буквам",
                        checked = settings.glideTypingEnabled,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(glideTypingEnabled = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Отображать след свайпа",
                        subtitle = "Выразительная лента по траектории пальца",
                        checked = settings.showGlideTrail,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showGlideTrail = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Курсор по пробелу",
                        subtitle = "Горизонтальный свайп по пробелу двигает курсор",
                        checked = settings.spacebarCursorControl,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(spacebarCursorControl = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Удаление слов от Backspace",
                        subtitle = "Свайп влево удаляет слова с кнопкой «Вернуть»",
                        checked = settings.backspaceSwipeDelete,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(backspaceSwipeDelete = v) } },
                    )
                }
            }

            // 5. Privacy, Clipboard & Personal Dictionary
            item(key = "privacy") {
                SettingsSectionCard(title = "Приватность, буфер и личный словарь") {
                    SettingsToggleRow(
                        title = "История буфера обмена",
                        subtitle = "Локально до 30 записей · автоочистка через 24 ч · пропускает пароли",
                        checked = settings.clipboardHistoryEnabled,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(clipboardHistoryEnabled = v) } },
                    )
                    SectionDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Личный словарь (${userWords.size})",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Хранится только на устройстве, отключается в Инкогнито",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { showUserWords = !showUserWords }) {
                            Text(if (showUserWords) "Скрыть" else "Показать")
                        }
                    }

                    if (showUserWords) {
                        if (userWords.isEmpty()) {
                            Text(
                                text = "Пока нет выученных слов",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        } else {
                            userWords.take(40).forEach { record ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "${record.word} (${record.language.code})",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                storageGateway.deleteUserWord(record.word, record.language)
                                                userWords = storageGateway.getAllUserWords()
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Удалить слово",
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                scope.launch { storageGateway.clearUnpinnedClipboard() }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Очистить буфер")
                        }
                        FilledTonalButton(
                            onClick = {
                                scope.launch {
                                    storageGateway.clearUserDictionary()
                                    userWords = emptyList()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Очистить словарь")
                        }
                    }
                }
            }

            // 6. Open-source & offline badge
            item(key = "about") {
                val burst = MaterialShapes.SoftBurst.toShape()
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(burst)
                                .background(MaterialTheme.colorScheme.tertiary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column {
                            Text(
                                text = "Открытый исходный код · Apache-2.0",
                                style = MaterialTheme.typography.titleSmallEmphasized,
                            )
                            Text(
                                text = "У приложения нет разрешения INTERNET — ни одна буква не покидает телефон.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SetupAndSandboxCard(
    imeEnabled: Boolean,
    imeSelected: Boolean,
    sandboxText: String,
    onSandboxChange: (String) -> Unit,
    onOpenImeSettings: () -> Unit,
    onShowImePicker: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (imeEnabled && imeSelected) Icons.Rounded.CheckCircle else Icons.Rounded.Keyboard,
                    contentDescription = null,
                    tint = colors.primary,
                )
                Column {
                    Text(
                        text = when {
                            imeEnabled && imeSelected -> "Klavia активна и готова к работе"
                            imeEnabled -> "Шаг 2: выберите Klavia по умолчанию"
                            else -> "Подключение клавиатуры"
                        },
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    Text(
                        text = "Включите в системе, выберите клавиатурой и сразу проверьте ниже",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!imeEnabled) {
                    Button(onClick = onOpenImeSettings, modifier = Modifier.weight(1f)) {
                        Text("1. Включить в системе")
                    }
                } else {
                    FilledTonalButton(onClick = onOpenImeSettings, modifier = Modifier.weight(1f)) {
                        Text("Настройки IME")
                    }
                }
                Button(
                    onClick = onShowImePicker,
                    enabled = imeEnabled,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (imeSelected) "Сменить" else "2. Выбрать Klavia")
                }
            }

            OutlinedTextField(
                value = sandboxText,
                onValueChange = onSandboxChange,
                label = { Text("Проверить клавиатуру (Т9, свайп, Инкогнито)") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SectionDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PalettePickerRow(
    selected: ThemePalette,
    dynamicActive: Boolean,
    onSelect: (ThemePalette) -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ThemePalette.entries.forEach { pal ->
            val isChosen = !dynamicActive && selected == pal
            val corner by animateDpAsState(
                targetValue = if (isChosen) 12.dp else 22.dp,
                animationSpec = motion.fastSpatialSpec(),
                label = "settingsSwatch",
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(pal) },
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(corner))
                        .background(KlaviaColorSchemes.swatchColor(pal)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isChosen) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color.White,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = pal.displayNameRu,
                    style = if (isChosen) MaterialTheme.typography.labelMediumEmphasized else MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> ConnectedChoiceRow(
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { idx, opt ->
            val isSelected = opt == selected
            val shape = when {
                isSelected -> RoundedCornerShape(20.dp)
                idx == 0 -> RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp, topEnd = 6.dp, bottomEnd = 6.dp)
                idx == options.lastIndex -> RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp)
                else -> RoundedCornerShape(6.dp)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(shape)
                    .background(if (isSelected) colors.primary else colors.secondaryContainer)
                    .clickable { onSelect(opt) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = labelOf(opt),
                    style = if (isSelected) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge,
                    color = if (isSelected) colors.onPrimary else colors.onSecondaryContainer,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun isKlaviaEnabled(context: Context): Boolean {
    val imm = context.getSystemService(InputMethodManager::class.java) ?: return false
    return imm.enabledInputMethodList.any { it.packageName == context.packageName }
}

private fun isKlaviaSelected(context: Context): Boolean {
    val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
    return current?.startsWith(context.packageName) == true
}
