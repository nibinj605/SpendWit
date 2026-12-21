package com.example.spendwit

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.spendwit.data.LocalRegistrationCooldown
import com.example.spendwit.data.UserProfile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Forest Green (#065F46) brand theme palette
private val BgTop = Color(0xFF022C22)
private val BgBottom = Color(0xFF0B0F0E)
private val PrimaryAccent = Color(0xFF34D399)
private val SecondaryAccent = Color(0xFF34D399)
private val PrimaryDeep = Color(0xFF065F46)
private val LightTint = Color(0xFFECFDF5)
private val DarkText = Color(0xFF022C22)
private val CardFill = Color.White.copy(alpha = 0.05f)
private val CardBorder = Color.White.copy(alpha = 0.09f)
private val SoftError = Color(0xFFFF8A80)
private val CardShape = RoundedCornerShape(24.dp)

private fun Modifier.glassCard(): Modifier =
    this
        .fillMaxWidth()
        .clip(CardShape)
        .background(CardFill)
        .border(1.dp, CardBorder, CardShape)

internal object NameValidator {
    const val MIN_LENGTH = 3
    const val MAX_LENGTH = 40

    // Unicode letters & combining marks (for Indic/accented scripts), spaces, apostrophes, hyphens, periods
    private val allowedCharsRegex = Regex("""^[\p{L}\p{M} .'\u2019-]+$""")
    private val whitespaceRegex = Regex("""\s+""")

    fun normalize(raw: String): String =
        raw.trim().replace(whitespaceRegex, " ")

    fun validate(raw: String): String? {
        val name = normalize(raw)
        if (name.isEmpty()) return null
        if (name.length < MIN_LENGTH) return "Name must be at least $MIN_LENGTH characters"
        if (name.length > MAX_LENGTH) return "Name must be at most $MAX_LENGTH characters"
        if (!allowedCharsRegex.matches(name)) {
            return "Name can only contain letters, spaces, hyphens, apostrophes, and periods"
        }
        val letters = name.filter { it.isLetter() }
        if (letters.length < 2) {
            return "Name must contain at least 2 letters"
        }
        val distinctLetters = letters.map { it.lowercaseChar() }.toSet()
        if (distinctLetters.size == 1) {
            return "Please enter a valid name"
        }
        return null
    }

    fun isValid(raw: String): Boolean {
        val name = normalize(raw)
        return name.isNotEmpty() && validate(name) == null
    }
}

@Composable
fun SignInScreen(
    localRegisterCooldownUntilMs: Long = 0L,
    onSignedIn: (UserProfile, Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var localName by rememberSaveable { mutableStateOf("") }
    var showLocalNoticeDialog by remember { mutableStateOf(false) }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(localRegisterCooldownUntilMs) {
        nowMs = System.currentTimeMillis()
        while (localRegisterCooldownUntilMs > System.currentTimeMillis()) {
            delay(500L)
            nowMs = System.currentTimeMillis()
        }
    }
    val cooldownRemainingMs = maxOf(0L, localRegisterCooldownUntilMs - nowMs)
    val isInCooldown = cooldownRemainingMs > 0L

    var lockOn by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val status = rememberFingerprintStatus()
    val fingerprintReady = status == FingerprintStatus.AVAILABLE
    val fingerprintHint = when (status) {
        FingerprintStatus.AVAILABLE -> "Enable fingerprint"
        FingerprintStatus.NOT_ENROLLED -> "No fingerprint added. Add one in your phone's Settings."
        FingerprintStatus.NO_HARDWARE -> "This phone has no fingerprint sensor."
        FingerprintStatus.UNAVAILABLE -> "Fingerprint isn't available right now."
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(BgTop, BgBottom)))
    ) {
        Backdrop()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // ---- Top: logo, heading, wallet ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .staggeredEntrance(index = 0, key = "signin_header"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LogoMark(boxSize = 32.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            buildAnnotatedString {
                                append("Spend")
                                withStyle(SpanStyle(color = SecondaryAccent)) { append("Wit") }
                            },
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Welcome to\nSpendWit 👋",
                        color = Color.White,
                        fontSize = 26.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Your money. Your control.",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Swoosh()
                }
                WalletIllustration(
                    modifier = Modifier.size(96.dp)
                )
            }

            Spacer(Modifier.height(6.dp))

            // ---- Method 1: Local Registration (Name Only) ----
            Column(
                modifier = Modifier
                    .staggeredEntrance(index = 1, key = "signin_local")
                    .glassCard()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text(
                    "📱 Register with Name",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "Store data directly on this phone without Google sign-in.",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(10.dp))

                val normalizedName = NameValidator.normalize(localName)
                val nameError = NameValidator.validate(localName)
                val isNameValid = NameValidator.isValid(localName)

                OutlinedTextField(
                    value = localName,
                    onValueChange = { input ->
                        val singleLine = input.replace("\n", "").replace("\r", "")
                        if (singleLine.length <= NameValidator.MAX_LENGTH) {
                            localName = singleLine
                        }
                    },
                    label = { Text("Your Name", color = Color.White.copy(alpha = 0.8f)) },
                    placeholder = { Text("e.g. Alex", color = Color.White.copy(alpha = 0.4f)) },
                    singleLine = true,
                    isError = nameError != null,
                    supportingText = if (nameError != null) {
                        {
                            Text(
                                nameError,
                                color = SoftError,
                                fontSize = 12.sp
                            )
                        }
                    } else if (isInCooldown) {
                        {
                            Text(
                                "Too many attempts. Please wait ${LocalRegistrationCooldown.formatWaitTime(cooldownRemainingMs)} before registering again.",
                                color = SoftError,
                                fontSize = 12.sp
                            )
                        }
                    } else null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = PrimaryAccent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                        errorBorderColor = SoftError,
                        cursorColor = PrimaryAccent,
                        errorCursorColor = SoftError,
                        focusedContainerColor = Color.White.copy(alpha = 0.05f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.03f),
                        errorContainerColor = Color.White.copy(alpha = 0.05f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))

                TactileButton(
                    onClick = {
                        if (isNameValid && !isInCooldown) {
                            localName = normalizedName
                            showLocalNoticeDialog = true
                        }
                    },
                    enabled = isNameValid && !isInCooldown && !busy,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PrimaryAccent,
                        contentColor = DarkText,
                        disabledContainerColor = PrimaryAccent.copy(alpha = 0.3f),
                        disabledContentColor = DarkText.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text(
                        if (isInCooldown) {
                            "Try again in ${LocalRegistrationCooldown.formatWaitTime(cooldownRemainingMs)}"
                        } else {
                            "Get Started"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // ---- OR Divider ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    color = Color.White.copy(alpha = 0.15f)
                )
                Text(
                    "OR",
                    color = Color.White.copy(alpha = 0.5f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    color = Color.White.copy(alpha = 0.15f)
                )
            }

            Spacer(Modifier.height(6.dp))

            // ---- Method 2: Google Sign-in (Cloud Backup) ----
            Column(
                modifier = Modifier
                    .staggeredEntrance(index = 2, key = "signin_google")
                    .glassCard()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlowingShield()
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "☁️ Register with Google",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Automatic cloud backup across devices.",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                val googleInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = {
                        busy = true
                        errorText = null
                        scope.launch {
                            val result = GoogleAuth.signIn(context)
                            busy = false
                            result
                                .onSuccess { user ->
                                    onSignedIn(GoogleAuth.profileOf(user), lockOn && fingerprintReady)
                                }
                                .onFailure { e ->
                                    Log.w("SpendWitAuth", "Sign-in failed", e)
                                    errorText = GoogleAuth.messageFor(e)
                                }
                        }
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(50),
                    color = Color.White,
                    interactionSource = googleInteraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .pressScale(googleInteraction)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = DarkText
                            )
                        } else {
                            GoogleG(boxSize = 18.dp)
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(20.dp)
                                    .background(Color(0xFFDADCE0))
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "Continue with Google",
                                color = Color(0xFF1F1F1F),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                errorText?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        it,
                        color = SoftError,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // ---- Card 2: App Security (fingerprint) ----
            val securityInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .staggeredEntrance(index = 3, key = "signin_security")
                    .pressScale(securityInteraction, pressedScale = 0.985f)
                    .glassCard()
                    .clickable(
                        enabled = fingerprintReady,
                        interactionSource = securityInteraction,
                        indication = ripple()
                    ) { lockOn = !lockOn }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(PrimaryDeep.copy(alpha = 0.75f)),
                    contentAlignment = Alignment.Center
                ) {
                    FingerprintGlyph(boxSize = 28.dp, color = PrimaryAccent)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "App Security",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        fingerprintHint,
                        color = if (fingerprintReady) Color.White.copy(alpha = 0.75f) else SoftError,
                        fontSize = 13.sp
                    )
                    Text(
                        "Quick and secure access to SpendWit.",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 12.sp
                    )
                }
                Spacer(Modifier.width(6.dp))
                Switch(
                    checked = lockOn && fingerprintReady,
                    onCheckedChange = { lockOn = it },
                    enabled = fingerprintReady,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = SecondaryAccent,
                        uncheckedThumbColor = Color.White.copy(alpha = 0.9f),
                        uncheckedTrackColor = Color.White.copy(alpha = 0.20f),
                        uncheckedBorderColor = Color.White.copy(alpha = 0.45f),
                        disabledUncheckedThumbColor = Color.White.copy(alpha = 0.45f),
                        disabledUncheckedTrackColor = Color.White.copy(alpha = 0.10f),
                        disabledUncheckedBorderColor = Color.White.copy(alpha = 0.25f)
                    )
                )
            }

            Spacer(Modifier.height(6.dp))

            // ---- Footer ----
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        color = Color.White.copy(alpha = 0.12f)
                    )
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = null,
                        tint = SecondaryAccent,
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .size(18.dp)
                    )
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        color = Color.White.copy(alpha = 0.12f)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Your privacy matters",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Your financial data is always protected.",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    if (showLocalNoticeDialog) {
        AlertDialog(
            onDismissRequest = { showLocalNoticeDialog = false },
            icon = {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(PrimaryDeep),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = null,
                        tint = PrimaryAccent,
                        modifier = Modifier.size(24.dp)
                    )
                }
            },
            title = {
                Text(
                    "Local Storage Notice",
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Text(
                    "Your expenses, incomes, and budgets will be stored directly on this phone.\n\nYou can link a Google account anytime in Settings to turn on Cloud Backup.",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TactileButton(
                    onClick = {
                        val normalized = NameValidator.normalize(localName)
                        if (NameValidator.isValid(normalized) && cooldownRemainingMs <= 0L) {
                            showLocalNoticeDialog = false
                            onSignedIn(
                                UserProfile(
                                    name = normalized,
                                    email = ""
                                ),
                                lockOn && fingerprintReady
                            )
                        }
                    },
                    enabled = !isInCooldown,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryDeep, contentColor = Color.White)
                ) {
                    Text("Got it, Continue")
                }
            },
            dismissButton = {
                TactileTextButton(onClick = { showLocalNoticeDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

// ---------------------------------------------------------------------------
// Drawing helpers
// ---------------------------------------------------------------------------

// Soft glow in the top corner and a wave along the bottom
@Composable
private fun Backdrop() {
    Canvas(Modifier.fillMaxSize()) {
        val w = this.size.width
        val h = this.size.height

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PrimaryAccent.copy(alpha = 0.35f), Color.Transparent),
                center = Offset(w * 0.9f, h * 0.1f),
                radius = w * 0.95f
            ),
            radius = w * 0.95f,
            center = Offset(w * 0.9f, h * 0.1f)
        )
    }
}

@Composable
private fun LogoMark(boxSize: Dp) {
    Canvas(Modifier.size(boxSize)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(PrimaryAccent, Offset(0f, h * 0.08f), Size(w, h * 0.84f), CornerRadius(w * 0.22f))
        drawRoundRect(DarkText, Offset(w * 0.56f, h * 0.36f), Size(w * 0.44f, h * 0.30f), CornerRadius(w * 0.14f))
        drawCircle(SecondaryAccent, radius = w * 0.06f, center = Offset(w * 0.74f, h * 0.51f))
    }
}

// The tapering underline below the tagline
@Composable
private fun Swoosh() {
    Canvas(
        Modifier
            .width(130.dp)
            .height(14.dp)
    ) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(0f, h * 0.95f)
            cubicTo(w * 0.3f, h * 0.2f, w * 0.7f, h * 0.1f, w, h * 0.45f)
        }
        drawPath(
            path,
            Brush.horizontalGradient(listOf(Color.Transparent, SecondaryAccent)),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

// Stand-in for the 3D wallet render: a card tucked into a tilted wallet
@Composable
private fun WalletIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = this.size.width
        val h = this.size.height
        val sparkleWidth = 2.5.dp.toPx()

        drawLine(SecondaryAccent, Offset(w * 0.33f, h * 0.03f), Offset(w * 0.37f, h * 0.12f), sparkleWidth, StrokeCap.Round)
        drawLine(SecondaryAccent, Offset(w * 0.46f, h * 0.0f), Offset(w * 0.47f, h * 0.10f), sparkleWidth, StrokeCap.Round)
        drawLine(SecondaryAccent, Offset(w * 0.18f, h * 0.14f), Offset(w * 0.27f, h * 0.2f), sparkleWidth, StrokeCap.Round)

        rotate(degrees = 12f, pivot = Offset(w * 0.5f, h * 0.55f)) {
            // card peeking out
            drawRoundRect(LightTint, Offset(w * 0.40f, h * 0.10f), Size(w * 0.44f, h * 0.46f), CornerRadius(w * 0.05f))
            drawRoundRect(SecondaryAccent, Offset(w * 0.47f, h * 0.20f), Size(w * 0.30f, h * 0.06f), CornerRadius(h * 0.03f))
            // back of the wallet
            drawRoundRect(PrimaryDeep, Offset(w * 0.22f, h * 0.30f), Size(w * 0.70f, h * 0.56f), CornerRadius(w * 0.09f))
            // front of the wallet
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(PrimaryAccent, PrimaryDeep),
                    start = Offset(w * 0.1f, h * 0.3f),
                    end = Offset(w * 0.7f, h * 0.9f)
                ),
                topLeft = Offset(w * 0.10f, h * 0.36f),
                size = Size(w * 0.72f, h * 0.56f),
                cornerRadius = CornerRadius(w * 0.09f)
            )
            // clasp
            drawRoundRect(PrimaryDeep, Offset(w * 0.60f, h * 0.55f), Size(w * 0.30f, h * 0.20f), CornerRadius(w * 0.07f))
            drawCircle(SecondaryAccent, radius = w * 0.04f, center = Offset(w * 0.72f, h * 0.65f))
        }
    }
}

private fun shieldPath(w: Float, h: Float): Path = Path().apply {
    moveTo(w * 0.5f, h * 0.04f)
    cubicTo(w * 0.62f, h * 0.14f, w * 0.78f, h * 0.18f, w * 0.92f, h * 0.18f)
    lineTo(w * 0.92f, h * 0.5f)
    cubicTo(w * 0.92f, h * 0.75f, w * 0.7f, h * 0.9f, w * 0.5f, h * 0.97f)
    cubicTo(w * 0.3f, h * 0.9f, w * 0.08f, h * 0.75f, w * 0.08f, h * 0.5f)
    lineTo(w * 0.08f, h * 0.18f)
    cubicTo(w * 0.22f, h * 0.18f, w * 0.38f, h * 0.14f, w * 0.5f, h * 0.04f)
    close()
}

@Composable
private fun ShieldIcon(boxSize: Dp, color: Color, mark: @Composable () -> Unit) {
    Box(Modifier.size(boxSize), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawPath(shieldPath(this.size.width, this.size.height), color)
        }
        mark()
    }
}

// Shield with a lock, inside soft glowing rings
@Composable
private fun GlowingShield() {
    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2f
            drawCircle(PrimaryAccent.copy(alpha = 0.12f), radius = r)
            drawCircle(PrimaryAccent.copy(alpha = 0.22f), radius = r * 0.82f)
        }
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(PrimaryDeep),
            contentAlignment = Alignment.Center
        ) {
            ShieldIcon(boxSize = 26.dp, color = SecondaryAccent) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

// Concentric arches that read as a fingerprint
@Composable
private fun FingerprintGlyph(boxSize: Dp, color: Color) {
    Canvas(Modifier.size(boxSize)) {
        val c = Offset(this.size.width / 2f, this.size.height * 0.52f)
        val strokeWidth = this.size.minDimension * 0.065f
        val maxRadius = this.size.minDimension / 2f * 0.9f
        listOf(0.18f, 0.38f, 0.58f, 0.78f, 0.98f).forEachIndexed { i, fraction ->
            val r = maxRadius * fraction
            drawArc(
                color = color,
                startAngle = 165f + i * 6f,
                sweepAngle = 215f + (i % 2) * 20f,
                useCenter = false,
                topLeft = Offset(c.x - r, c.y - r),
                size = Size(r * 2f, r * 2f),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
fun GoogleG(boxSize: Dp) {
    Canvas(Modifier.size(boxSize)) {
        val s = this.size.minDimension
        val strokeWidth = s * 0.22f
        val r = (s - strokeWidth) / 2f
        val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
        val arcSize = Size(r * 2f, r * 2f)

        fun arc(color: Color, start: Float, sweep: Float) {
            drawArc(
                color = color,
                startAngle = start,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth)
            )
        }
        arc(Color(0xFFEA4335), 200f, 115f) // red: left, over the top
        arc(Color(0xFFFBBC05), 135f, 65f)  // yellow: lower left
        arc(Color(0xFF34A853), 45f, 90f)   // green: bottom
        arc(Color(0xFF4285F4), -5f, 50f)   // blue: right side
        drawRect(
            Color(0xFF4285F4),
            topLeft = Offset(s / 2f, s / 2f - strokeWidth / 2f),
            size = Size(s / 2f, strokeWidth)
        )
    }
}
