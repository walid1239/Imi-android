package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.R
import com.walid.chat.core.AppLanguage
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.TextPrimary

internal data class AuthDesignCopy(
    val brandTagline: String,
    val welcomeBackTitle: String,
    val welcomeBackSubtitle: String,
    val registerTitle: String,
    val registerSubtitle: String,
    val quickSignInLabel: String,
    val orContinueWith: String,
    val continueWithGoogle: String,
    val continueWithFacebook: String,
    val googleShort: String,
    val facebookShort: String,
    val passwordRuleHint: String,
    val noAccountPrefix: String,
    val haveAccountPrefix: String,
    val googleConfigMissing: String,
    val facebookProviderUnavailable: String,
    val accountExistsDifferentProvider: String,
    val noGoogleAccountFound: String
)

internal object AuthDesignStrings {
    fun get(language: AppLanguage): AuthDesignCopy = when (language) {
        AppLanguage.ARABIC -> AuthDesignCopy(
            brandTagline = "محادثات مشفّرة • حالات • أكاديمية",
            welcomeBackTitle = "مرحباً بعودتك",
            welcomeBackSubtitle = "اختر طريقة الدخول المفضلة للمتابعة بأمان",
            registerTitle = "إنشاء حساب جديد",
            registerSubtitle = "انضم إلى مجتمع IMI في خطوات بسيطة",
            quickSignInLabel = "الدخول السريع بلمسة واحدة",
            orContinueWith = "أو عبر البريد الإلكتروني",
            continueWithGoogle = "المتابعة باستخدام Google",
            continueWithFacebook = "المتابعة باستخدام Facebook",
            googleShort = "Google",
            facebookShort = "Facebook",
            passwordRuleHint = "8 أحرف على الأقل تتضمن حرفاً ورقماً",
            noAccountPrefix = "ليس لديك حساب؟",
            haveAccountPrefix = "لديك حساب بالفعل؟",
            googleConfigMissing = "إعداد تسجيل الدخول عبر Google غير مكتمل في هذا الإصدار.",
            facebookProviderUnavailable = "تسجيل الدخول عبر Facebook غير مفعّل بعد في إعدادات المزوّد.",
            accountExistsDifferentProvider = "هذا البريد مرتبط بطريقة دخول أخرى. سجّل الدخول بنفس الطريقة السابقة ثم يمكنك ربط الحسابات من الإعدادات.",
            noGoogleAccountFound = "لم يتم العثور على حساب Google جاهز على هذا الجهاز. أضف حساباً أو استخدم البريد وكلمة المرور."
        )
        AppLanguage.FRENCH -> AuthDesignCopy(
            brandTagline = "Messages chiffrés • Statuts • Académie",
            welcomeBackTitle = "Bon retour",
            welcomeBackSubtitle = "Choisissez votre mode de connexion pour continuer",
            registerTitle = "Créer un compte",
            registerSubtitle = "Rejoignez la communauté IMI en quelques secondes",
            quickSignInLabel = "Connexion rapide",
            orContinueWith = "Ou avec votre e-mail",
            continueWithGoogle = "Continuer avec Google",
            continueWithFacebook = "Continuer avec Facebook",
            googleShort = "Google",
            facebookShort = "Facebook",
            passwordRuleHint = "8 caractères min. avec lettre et chiffre",
            noAccountPrefix = "Pas encore de compte ?",
            haveAccountPrefix = "Vous avez déjà un compte ?",
            googleConfigMissing = "La configuration Google Sign-In est incomplète dans cette version.",
            facebookProviderUnavailable = "Facebook Login n'est pas encore activé dans les paramètres du fournisseur.",
            accountExistsDifferentProvider = "Cet e-mail est déjà lié à une autre méthode de connexion. Connectez-vous avec cette méthode puis associez vos comptes dans les paramètres.",
            noGoogleAccountFound = "Aucun compte Google disponible sur cet appareil."
        )
        AppLanguage.SPANISH -> AuthDesignCopy(
            brandTagline = "Chats cifrados • Estados • Academia",
            welcomeBackTitle = "Bienvenido de nuevo",
            welcomeBackSubtitle = "Elige tu método de acceso para continuar",
            registerTitle = "Crear una cuenta",
            registerSubtitle = "Únete a la comunidad IMI en segundos",
            quickSignInLabel = "Acceso rápido",
            orContinueWith = "O con tu correo",
            continueWithGoogle = "Continuar con Google",
            continueWithFacebook = "Continuar con Facebook",
            googleShort = "Google",
            facebookShort = "Facebook",
            passwordRuleHint = "Mín. 8 caracteres con letra y número",
            noAccountPrefix = "¿No tienes cuenta?",
            haveAccountPrefix = "¿Ya tienes una cuenta?",
            googleConfigMissing = "La configuración de Google Sign-In no está completa en esta compilación.",
            facebookProviderUnavailable = "Facebook Login aún no está activado en la configuración del proveedor.",
            accountExistsDifferentProvider = "Este correo ya está vinculado a otro método de acceso. Inicia sesión con ese método primero.",
            noGoogleAccountFound = "No se encontró ninguna cuenta de Google disponible en este dispositivo."
        )
        AppLanguage.GERMAN -> AuthDesignCopy(
            brandTagline = "Verschlüsselte Chats • Status • Akademie",
            welcomeBackTitle = "Willkommen zurück",
            welcomeBackSubtitle = "Wähle deine Anmeldemethode, um fortzufahren",
            registerTitle = "Konto erstellen",
            registerSubtitle = "Werde in wenigen Sekunden Teil von IMI",
            quickSignInLabel = "Schnellanmeldung",
            orContinueWith = "Oder per E-Mail",
            continueWithGoogle = "Weiter mit Google",
            continueWithFacebook = "Weiter mit Facebook",
            googleShort = "Google",
            facebookShort = "Facebook",
            passwordRuleHint = "Mind. 8 Zeichen mit Buchstabe und Zahl",
            noAccountPrefix = "Noch kein Konto?",
            haveAccountPrefix = "Bereits ein Konto?",
            googleConfigMissing = "Die Google-Anmeldung ist in dieser Version nicht vollständig eingerichtet.",
            facebookProviderUnavailable = "Facebook Login ist in den Anbieter-Einstellungen noch nicht aktiviert.",
            accountExistsDifferentProvider = "Diese E-Mail ist bereits mit einer anderen Anmeldemethode verknüpft.",
            noGoogleAccountFound = "Auf diesem Gerät wurde kein Google-Konto gefunden."
        )
        AppLanguage.TURKISH -> AuthDesignCopy(
            brandTagline = "Şifreli Sohbetler • Durum • Akademi",
            welcomeBackTitle = "Tekrar hoş geldiniz",
            welcomeBackSubtitle = "Devam etmek için giriş yöntemini seçin",
            registerTitle = "Hesap oluştur",
            registerSubtitle = "Birkaç saniyede IMI topluluğuna katılın",
            quickSignInLabel = "Hızlı Giriş",
            orContinueWith = "Veya e-posta ile",
            continueWithGoogle = "Google ile devam et",
            continueWithFacebook = "Facebook ile devam et",
            googleShort = "Google",
            facebookShort = "Facebook",
            passwordRuleHint = "Harf ve rakam içeren en az 8 karakter",
            noAccountPrefix = "Hesabınız yok mu?",
            haveAccountPrefix = "Zaten hesabınız var mı?",
            googleConfigMissing = "Bu sürümde Google ile giriş yapılandırması eksik.",
            facebookProviderUnavailable = "Facebook ile giriş henüz sağlayıcı ayarlarında etkin değil.",
            accountExistsDifferentProvider = "Bu e-posta başka bir giriş yöntemiyle zaten bağlı. Önce o yöntemle giriş yapın.",
            noGoogleAccountFound = "Bu cihazda uygun bir Google hesabı bulunamadı."
        )
        AppLanguage.ENGLISH -> AuthDesignCopy(
            brandTagline = "Encrypted Chats • Status • Academy",
            welcomeBackTitle = "Welcome Back",
            welcomeBackSubtitle = "Choose your preferred sign-in method to continue",
            registerTitle = "Create Account",
            registerSubtitle = "Join the IMI community in a few simple steps",
            quickSignInLabel = "Quick One-Tap Sign-In",
            orContinueWith = "Or continue with email",
            continueWithGoogle = "Continue with Google",
            continueWithFacebook = "Continue with Facebook",
            googleShort = "Google",
            facebookShort = "Facebook",
            passwordRuleHint = "At least 8 characters with a letter & number",
            noAccountPrefix = "Don't have an account?",
            haveAccountPrefix = "Already have an account?",
            googleConfigMissing = "Google Sign-In configuration is incomplete in this build.",
            facebookProviderUnavailable = "Facebook Login is not enabled yet in provider settings.",
            accountExistsDifferentProvider = "This email is already linked to another sign-in method. Sign in with that method first, then link accounts in Settings.",
            noGoogleAccountFound = "No Google account found on this device. Add an account or sign in with email and password."
        )
    }
}

/**
 * Modern midnight-indigo aurora hero header tailored for the floating auth card sheet.
 */
@Composable
internal fun AuthWaveHeader(
    appName: String,
    surfaceColor: Color,
    appLanguage: AppLanguage,
    tagline: String = "",
    onLanguageChange: ((AppLanguage?) -> Unit)?,
    modifier: Modifier = Modifier
) {
    var languageMenuExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(210.dp)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF07112E),
                        Color(0xFF132A6B),
                        Color(0xFF34227A)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(950f, 620f)
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF38BDF8).copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(w * 0.14f, h * 0.24f),
                    radius = w * 0.44f
                ),
                center = Offset(w * 0.14f, h * 0.24f),
                radius = w * 0.44f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFA855F7).copy(alpha = 0.24f), Color.Transparent),
                    center = Offset(w * 0.86f, h * 0.20f),
                    radius = w * 0.40f
                ),
                center = Offset(w * 0.86f, h * 0.20f),
                radius = w * 0.40f
            )

            val crestWave = Path().apply {
                moveTo(0f, h * 0.70f)
                cubicTo(w * 0.28f, h * 0.56f, w * 0.60f, h * 0.86f, w, h * 0.64f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                path = crestWave,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF3D6BFF).copy(alpha = 0.45f),
                        Color(0xFF06B6D4).copy(alpha = 0.42f),
                        Color(0xFF9333EA).copy(alpha = 0.40f)
                    ),
                    start = Offset(0f, h * 0.60f),
                    end = Offset(w, h * 0.85f)
                )
            )

            // Soft bottom blend for floating card transition
            val baseFill = Path().apply {
                moveTo(0f, h * 0.86f)
                cubicTo(w * 0.35f, h * 0.78f, w * 0.68f, h * 0.94f, w, h * 0.84f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(path = baseFill, color = surfaceColor.copy(alpha = 0.22f))
        }

        if (onLanguageChange != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Surface(
                    color = Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { languageMenuExpanded = true }
                        .testTag("auth_language_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Language,
                            contentDescription = appLanguage.nativeName,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${appLanguage.flag} ${appLanguage.code.uppercase()}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = Icons.Filled.ArrowDropDown,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                DropdownMenu(
                    expanded = languageMenuExpanded,
                    onDismissRequest = { languageMenuExpanded = false }
                ) {
                    AppLanguage.entries.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${option.flag} ${option.nativeName}",
                                    fontWeight = if (option == appLanguage) FontWeight.Bold else FontWeight.Normal,
                                    color = if (option == appLanguage) Blue else TextPrimary
                                )
                            },
                            onClick = {
                                languageMenuExpanded = false
                                onLanguageChange(option)
                            },
                            modifier = Modifier.testTag("auth_language_option_${option.code}")
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(bottom = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(56.dp)
                        .shadow(elevation = 14.dp, shape = RoundedCornerShape(18.dp), ambientColor = Color(0xFF38BDF8))
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .padding(3.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.imi_launcher_logo_1795691721103),
                        contentDescription = appName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(15.dp))
                    )
                }
                Text(
                    text = appName,
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.5.sp,
                    modifier = Modifier.testTag("auth_brand_balloon")
                )
            }
            if (tagline.isNotBlank()) {
                Surface(
                    color = Color.White.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                ) {
                    Text(
                        text = tagline,
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

/**
 * Crisp multi-color Google "G" emblem rendered via Compose Canvas.
 */
@Composable
internal fun GoogleBrandMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val stroke = size.width * 0.21f
        val r = (size.minDimension - stroke) / 2f
        val topLeft = Offset(stroke / 2f, stroke / 2f)
        val arcSize = androidx.compose.ui.geometry.Size(r * 2f, r * 2f)

        drawArc(
            color = Color(0xFFEA4335),
            startAngle = -155f,
            sweepAngle = 115f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 140f,
            sweepAngle = 65f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 40f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -10f,
            sweepAngle = 55f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(size.width * 0.50f, size.height * 0.50f),
            end = Offset(size.width * 0.92f, size.height * 0.50f),
            strokeWidth = stroke,
            cap = StrokeCap.Butt
        )
    }
}
