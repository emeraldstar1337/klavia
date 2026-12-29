package dev.klavia.ime.settings

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.klavia.core.model.HapticStrength
import dev.klavia.core.model.KeyCornerStyle
import dev.klavia.core.model.KeyboardHeightPreset
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KlaviaSettings
import dev.klavia.core.model.OneHandedMode
import dev.klavia.core.model.ThemeMode
import dev.klavia.core.model.ThemePalette
import dev.klavia.ime.R
import dev.klavia.ime.data.DictionaryImportResult
import dev.klavia.ime.data.DirectBootStorageGateway
import dev.klavia.ime.data.ImportedDictInfo
import dev.klavia.ime.data.ImportedDictionaryManager
import dev.klavia.ime.data.KlaviaStorageProvider
import dev.klavia.ime.data.PreferencesRepository
import dev.klavia.ime.ui.theme.KlaviaColorSchemes
import dev.klavia.ime.ui.theme.KlaviaExpressiveTheme
import dev.klavia.ime.ui.theme.KlaviaGoogleSans
import kotlinx.coroutines.launch

class SettingsActivity : ComponentActivity() {

    private lateinit var prefsRepository: PreferencesRepository
    private lateinit var storageGateway: DirectBootStorageGateway

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        prefsRepository = KlaviaStorageProvider.preferencesRepository(this)
        storageGateway = KlaviaStorageProvider.storageGateway(this)

        setContent {
            val settings by prefsRepository.settings.collectAsState()
            KlaviaExpressiveTheme(
                palette = settings.palette,
                themeMode = settings.themeMode,
                useDynamicColor = settings.useDynamicColor,
                incognito = false,
                amoledBlack = settings.amoledBlack,
                customAccentArgb = settings.customAccentArgb,
            ) {
                KlaviaSettingsScreen(
                    settings = settings,
                    storageGateway = storageGateway,
                    onUpdateSettings = { transform ->
                        prefsRepository.updateAsync(transform)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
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

    var importedDicts by remember { mutableStateOf<Map<KeyboardLanguage, ImportedDictInfo>>(emptyMap()) }
    var pendingImportLang by remember { mutableStateOf<KeyboardLanguage?>(null) }
    var importStatusMessage by remember { mutableStateOf<String?>(null) }
    var privacyStatusMessage by remember { mutableStateOf<String?>(null) }

    val importPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val lang = pendingImportLang ?: return@rememberLauncherForActivityResult
        pendingImportLang = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            importStatusMessage = "Импортирую словарь (${lang.displayName})..."
            when (val res = ImportedDictionaryManager.importFromUri(context, uri, lang)) {
                is DictionaryImportResult.Success -> {
                    importedDicts = ImportedDictionaryManager.inspectAll(context)
                    importStatusMessage = "Готово (${lang.displayName}): ${res.info.wordCount} слов, ${res.info.bigramCount} биграмм"
                }
                is DictionaryImportResult.Failure -> {
                    importStatusMessage = res.reasonRu
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        importedDicts = ImportedDictionaryManager.inspectAll(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                imeEnabled = isKlaviaEnabled(context)
                imeSelected = isKlaviaSelected(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
                        text = "Material 3 Expressive · v${dev.klavia.ime.BuildConfig.VERSION_NAME} · 100% оффлайн",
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

            // 2. Appearance, Custom Theme Editor & AMOLED
            item(key = "appearance") {
                SettingsSectionCard(title = "Внешний вид и редактор тем") {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SettingsToggleRow(
                            title = "Dynamic Color (цвета обоев)",
                            subtitle = "Автоматическая M3-палитра системы",
                            checked = settings.useDynamicColor && settings.customAccentArgb == null,
                            onCheckedChange = { v ->
                                onUpdateSettings { it.copy(useDynamicColor = v, customAccentArgb = null) }
                            },
                        )
                        SectionDivider()
                    }

                    Text(
                        text = "Встроенная палитра",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                    )
                    PalettePickerRow(
                        selected = settings.palette,
                        dynamicOrCustomActive = settings.useDynamicColor || settings.customAccentArgb != null,
                        onSelect = { pal ->
                            onUpdateSettings { it.copy(useDynamicColor = false, customAccentArgb = null, palette = pal) }
                        },
                    )

                    Spacer(Modifier.height(12.dp))
                    SectionDivider()
                    CustomColorPickerBlock(
                        title = "Свой цвет акцента темы",
                        subtitle = if (settings.customAccentArgb != null) "Активна пользовательская тема" else "Выберите любой оттенок для генерации M3E-темы",
                        selectedArgb = settings.customAccentArgb,
                        onSelectArgb = { argb ->
                            onUpdateSettings { it.copy(useDynamicColor = false, customAccentArgb = argb) }
                        },
                        onReset = {
                            onUpdateSettings { it.copy(customAccentArgb = null) }
                        },
                    )

                    Spacer(Modifier.height(10.dp))
                    SectionDivider()
                    Text(
                        text = "Тема",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                    )
                    ConnectedChoiceRow(
                        options = ThemeMode.entries,
                        selected = settings.themeMode,
                        labelOf = { it.displayNameRu },
                        onSelect = { mode -> onUpdateSettings { it.copy(themeMode = mode) } },
                    )

                    Spacer(Modifier.height(6.dp))
                    SettingsToggleRow(
                        title = "AMOLED-чёрный фон",
                        subtitle = "Чисто чёрная подложка #000000 в тёмной теме и Инкогнито",
                        checked = settings.amoledBlack,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(amoledBlack = v) } },
                    )

                    SectionDivider()
                    Text(
                        text = "Форма клавиш",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                    )
                    ConnectedChoiceRow(
                        options = KeyCornerStyle.entries,
                        selected = settings.keyCornerStyle,
                        labelOf = { it.displayNameRu },
                        onSelect = { style -> onUpdateSettings { it.copy(keyCornerStyle = style) } },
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

            // 3. One-Handed & Split Layout
            item(key = "ergonomics") {
                SettingsSectionCard(title = "Режим одной рукой и сплит") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 8.dp),
                    ) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(dev.klavia.ime.R.drawable.ic_one_handed),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Режим одной рукой",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ConnectedChoiceRow(
                        options = OneHandedMode.entries,
                        selected = settings.oneHandedMode,
                        labelOf = { it.displayNameRu },
                        onSelect = { mode -> onUpdateSettings { it.copy(oneHandedMode = mode) } },
                    )
                    Spacer(Modifier.height(8.dp))
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Разделённая клавиатура на широких экранах",
                        subtitle = "Автоматический сплит на планшетах, складных экранах и в альбоме (≥600dp)",
                        checked = settings.splitLayoutOnWideScreens,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(splitLayoutOnWideScreens = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Всегда использовать разделённую раскладку",
                        subtitle = "Включает сплит вручную даже на обычном экране",
                        checked = settings.forceSplitLayout,
                        onCheckedChange = { v ->
                            onUpdateSettings {
                                it.copy(
                                    forceSplitLayout = v,
                                    oneHandedMode = if (v) OneHandedMode.OFF else it.oneHandedMode,
                                )
                            }
                        },
                    )
                }
            }

            // 4. Languages & Offline Dictionaries
            item(key = "languages") {
                SettingsSectionCard(title = "Языки и офлайн-словари") {
                    KeyboardLanguage.entries.forEachIndexed { idx, lang ->
                        if (idx > 0) SectionDivider()
                        val enabled = lang in settings.enabledLanguages
                        val imported = importedDicts[lang]
                        val dictStatus = when {
                            imported != null -> "${lang.layoutLabelRu} · импорт: ${imported.wordCount} слов, ${imported.bigramCount} биграмм"
                            lang == KeyboardLanguage.RU -> "${lang.layoutLabelRu} · встроенный: 226 тыс. слов, 40 тыс. биграмм"
                            lang == KeyboardLanguage.EN -> "${lang.layoutLabelRu} · встроенный: 160 тыс. слов, 40 тыс. биграмм"
                            else -> "${lang.layoutLabelRu} · словарь можно импортировать ниже"
                        }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            SettingsToggleRow(
                                title = lang.displayName,
                                subtitle = dictStatus,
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
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        pendingImportLang = lang
                                        importPickerLauncher.launch(arrayOf("*/*"))
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.UploadFile,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.size(6.dp))
                                    Text(
                                        text = if (imported != null) "Заменить словарь" else "Импорт .kdict / .combined / .txt",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                if (imported != null) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                ImportedDictionaryManager.deleteImported(context, lang)
                                                importedDicts = ImportedDictionaryManager.inspectAll(context)
                                                importStatusMessage = "Импортированный словарь (${lang.displayName}) удалён"
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Удалить импорт",
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!importStatusMessage.isNullOrEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = importStatusMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = 4.dp),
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

            // 5. T9, Suggestions (including Primary Suggestion highlight & width controls!) & Gestures
            item(key = "t9_gestures") {
                SettingsSectionCard(title = "Т9, подсказки и жесты") {
                    SettingsToggleRow(
                        title = "Подсказки слов",
                        subtitle = "Показывать 3 подсказки и ответы инлайн-калькулятора",
                        checked = settings.showSuggestions,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showSuggestions = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Растягивать главную подсказку",
                        subtitle = "Если выкл. — всегда аккуратная сетка из 3 слотов без растягивания на всю строку",
                        checked = settings.expandPrimarySuggestion,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(expandPrimarySuggestion = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Выделять цветом главную подсказку",
                        subtitle = "Если выкл. — главная подсказка остаётся нейтрального цвета",
                        checked = settings.highlightPrimarySuggestion,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(highlightPrimarySuggestion = v) } },
                    )

                    if (settings.highlightPrimarySuggestion) {
                        // Live pill preview + custom highlight color selector
                        val previewBg = settings.suggestionHighlightArgb?.let { Color(it) }
                            ?: MaterialTheme.colorScheme.tertiaryContainer
                        val previewFg = settings.suggestionHighlightArgb?.let { KlaviaColorSchemes.contrastOnColor(Color(it)) }
                            ?: MaterialTheme.colorScheme.onTertiaryContainer

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(17.dp))
                                    .background(previewBg),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "привет",
                                    fontFamily = KlaviaGoogleSans,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = previewFg,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(17.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "как",
                                    fontFamily = KlaviaGoogleSans,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(17.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "дела",
                                    fontFamily = KlaviaGoogleSans,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        CustomColorPickerBlock(
                            title = "Цвет выделения главной подсказки",
                            subtitle = if (settings.suggestionHighlightArgb != null) "Выбран свой цвет" else "Авто (цвет из активной M3E-темы)",
                            selectedArgb = settings.suggestionHighlightArgb,
                            onSelectArgb = { argb ->
                                onUpdateSettings { it.copy(suggestionHighlightArgb = argb) }
                            },
                            onReset = {
                                onUpdateSettings { it.copy(suggestionHighlightArgb = null) }
                            },
                        )
                    }

                    SectionDivider()
                    SettingsToggleRow(
                        title = "Автоисправление опечаток",
                        subtitle = "2D-координаты касаний, е/ё и сплит пробелов; 1 тап Backspace откатывает",
                        checked = settings.autoCorrect,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(autoCorrect = v) } },
                    )
                    SectionDivider()
                    SettingsToggleRow(
                        title = "Предсказание следующего слова",
                        subtitle = "По 80 000 встроенных оффлайн-биграмм (RU + EN)",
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
                        subtitle = "Свайп влево от Backspace быстро удаляет слова",
                        checked = settings.backspaceSwipeDelete,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(backspaceSwipeDelete = v) } },
                    )
                }
            }

            // 6. Privacy & Clipboard
            item(key = "privacy") {
                SettingsSectionCard(title = "Приватность и буфер обмена") {
                    SettingsToggleRow(
                        title = "История буфера обмена",
                        subtitle = "До 30 записей локально · автоочистка через 24 ч · отключается в Инкогнито, логинах и паролях",
                        checked = settings.clipboardHistoryEnabled,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(clipboardHistoryEnabled = v) } },
                    )
                    Spacer(Modifier.height(6.dp))
                    FilledTonalButton(
                        onClick = {
                            scope.launch { storageGateway.clearUnpinnedClipboard() }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Очистить незакреплённый буфер")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            KlaviaStorageProvider.personalUserDictionary(context).clearAll()
                            privacyStatusMessage = "Личный словарь и отменённые автозамены очищены"
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Очистить личный словарь")
                    }
                    if (!privacyStatusMessage.isNullOrEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = privacyStatusMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // 7. Open-source & Incognito badge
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
                                .size(42.dp)
                                .clip(burst)
                                .background(MaterialTheme.colorScheme.tertiary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_incognito),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column {
                            Text(
                                text = "Открытый исходный код · Apache-2.0",
                                style = MaterialTheme.typography.titleSmallEmphasized,
                            )
                            Text(
                                text = "Без разрешения INTERNET · Инкогнито включается автоматически на полях логина и пароля · 1 721 3D-эмодзи Android 17.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomColorPickerBlock(
    title: String,
    subtitle: String,
    selectedArgb: Long?,
    onSelectArgb: (Long) -> Unit,
    onReset: () -> Unit,
) {
    val initialHue = remember(selectedArgb) {
        if (selectedArgb != null) {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(selectedArgb.toInt(), hsv)
            hsv[0]
        } else {
            160f
        }
    }
    var hue by remember { mutableFloatStateOf(initialHue) }
    var isDraggingSlider by remember { mutableStateOf(false) }

    LaunchedEffect(initialHue) {
        if (!isDraggingSlider) {
            hue = initialHue
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selectedArgb != null) {
                OutlinedButton(
                    onClick = onReset,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("Авто", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            KlaviaColorSchemes.CustomColorSwatches.forEach { (label, argb) ->
                val isSelected = selectedArgb == argb
                val color = Color(argb)
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            BorderStroke(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                            ),
                            CircleShape,
                        )
                        .clickable { onSelectArgb(argb) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = label,
                            tint = KlaviaColorSchemes.contrastOnColor(color),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        val sliderColor = KlaviaColorSchemes.hsvToColor(hue, 0.72f, 0.78f)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(sliderColor),
            )
            Slider(
                value = hue,
                onValueChange = { nextHue ->
                    isDraggingSlider = true
                    hue = nextHue
                },
                onValueChangeFinished = {
                    isDraggingSlider = false
                    val argb = KlaviaColorSchemes.hsvToColor(hue, 0.72f, 0.76f).toArgb().toLong() and 0xFFFFFFFFL
                    onSelectArgb(argb)
                },
                valueRange = 0f..360f,
                colors = SliderDefaults.colors(
                    thumbColor = sliderColor,
                    activeTrackColor = sliderColor,
                ),
                modifier = Modifier.weight(1f),
            )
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
                label = { Text("Проверить клавиатуру (Т9, курсор, 50*50, эмодзи)") },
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
    dynamicOrCustomActive: Boolean,
    onSelect: (ThemePalette) -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ThemePalette.entries.forEach { pal ->
            val isChosen = !dynamicOrCustomActive && selected == pal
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
