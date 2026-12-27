package net.yukh.twinbox.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.PanelHi
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain

/**
 * Поле ввода под пульт — PressToTypeField из homepanel: пока не нажали OK, поле
 * readOnly, иначе клавиатура выскакивает от одного прохода фокуса мимо поля.
 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Uri,
    focusRequester: FocusRequester? = null,
    autoFocus: Boolean = false,
    actionFocus: FocusRequester? = null,
    downFocus: FocusRequester? = actionFocus,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onDone: () -> Unit = {},
) {
    val tv = isTvDevice()
    val ambient = LocalAmbient.current
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    var editing by remember { mutableStateOf(false) }
    val ownRequester = remember { FocusRequester() }
    val requester = focusRequester ?: ownRequester
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }

    LaunchedEffect(value, field.text) {
        if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    }
    if (autoFocus) AutoFocus(requester)
    if (tv) {
        LaunchedEffect(src) {
            src.interactions.collect { if (it is PressInteraction.Release) editing = true }
        }
        LaunchedEffect(editing) { if (editing) keyboard?.show() }
    }

    val selection = field.selection
    val shape = RoundedCornerShape(10.dp)
    Column(modifier.padding(bottom = 12.dp)) {
        Text(label, color = if (focused) Accent else TextDim, fontSize = 15.sp, modifier = Modifier.padding(bottom = 4.dp))
        BasicTextField(
            value = field,
            onValueChange = { v ->
                field = v
                onValueChange(v.text)
            },
            singleLine = true,
            readOnly = tv && !editing,
            interactionSource = src,
            textStyle = TextStyle(color = TextMain, fontSize = 18.sp),
            cursorBrush = SolidColor(Accent),
            visualTransformation = if (password) PasswordVisualTransformation() else visualTransformation,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (password && keyboardType != KeyboardType.NumberPassword) KeyboardType.Password else keyboardType,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = {
                editing = false
                keyboard?.hide()
                if (tv && actionFocus != null) actionFocus.requestFocus() else onDone()
            }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(requester)
                .focusProperties {
                    if (downFocus != null) down = downFocus
                    if (actionFocus != null) next = actionFocus
                }
                .wakeFocus(if (editing) ({
                    editing = true
                    field = field.copy(selection = TextRange(selection.start.coerceAtMost(field.text.length), selection.end.coerceAtMost(field.text.length)))
                    // Leave the existing IME session alone if Android kept it across the dream.
                    if (ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) != true) {
                        keyboard?.show()
                    }
                }) else null)
                .onFocusChanged {
                    if (!it.isFocused && ambient?.sleeping != true && ambient?.restoring != true) editing = false
                }
                // Стрелки встроенного поля двигают фокус только с «настоящего» D-pad;
                // пульты, которые система видит клавиатурой, застревали бы в поле.
                .onPreviewKeyEvent { e ->
                    if (!tv || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val dir = when (e.key) {
                        Key.DirectionUp -> FocusDirection.Up
                        Key.DirectionDown -> FocusDirection.Down
                        Key.DirectionLeft -> if (editing) null else FocusDirection.Left
                        Key.DirectionRight -> if (editing) null else FocusDirection.Right
                        else -> null
                    } ?: return@onPreviewKeyEvent false
                    focusManager.moveFocus(dir)
                    true
                }
                .onKeyEvent { e ->
                    val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    if (tv && !editing && ok && e.type == KeyEventType.KeyUp) {
                        editing = true
                        true
                    } else {
                        false
                    }
                },
            decorationBox = { inner ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(PanelHi, shape)
                        .border(if (focused) 3.dp else 1.dp, if (focused) Accent else Color(0xFF2C3542), shape)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    if (field.text.isEmpty()) Text(placeholder, color = TextDim, fontSize = 18.sp)
                    inner()
                }
            },
        )
    }
}
