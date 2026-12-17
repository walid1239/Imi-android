package com.walid.chat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.EmailAuthProvider
import com.walid.chat.ui.IMIApp
import com.walid.chat.ui.theme.IMITheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val auth = if (FirebaseApp.getApps(applicationContext).isNotEmpty()) FirebaseAuth.getInstance() else null
        setContent {
            IMITheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    if (auth == null) Text("Firebase غير مهيأ")
                    else EmailGate(auth)
                }
            }
        }
    }
}

@Composable
private fun EmailGate(auth: FirebaseAuth) {
    var ready by remember { mutableStateOf(auth.currentUser?.let { !it.isAnonymous && it.isEmailVerified } == true) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { action() }
            catch (e: Exception) { message = e.localizedMessage ?: "تعذرت المصادقة" }
            finally { busy = false }
        }
    }
    if (ready) {
        Column(Modifier.fillMaxSize()) {
            TextButton(onClick = { auth.signOut(); ready = false; password = ""; message = "" }) { Text("تسجيل الخروج") }
            Box(Modifier.weight(1f)) { IMIApp(cloudSessionMessage = "متصل • البريد الإلكتروني موثق") }
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("حساب IMI", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(email, { email = it }, label = { Text("البريد الإلكتروني") }, singleLine = true, enabled = !busy)
        OutlinedTextField(password, { password = it }, label = { Text("كلمة المرور") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !busy)
        Button(enabled = !busy && email.isNotBlank() && password.length >= 6, onClick = {
            perform {
                val user = auth.currentUser
                val result = if (user?.isAnonymous == true) user.linkWithCredential(EmailAuthProvider.getCredential(email.trim(), password)).await()
                    else auth.createUserWithEmailAndPassword(email.trim(), password).await()
                result.user?.sendEmailVerification()?.await()
                password = ""
                message = "أرسل رابط التأكيد إلى بريدك."
            }
        }) { Text("إنشاء حساب أو ترقية حساب الضيف") }
        Button(enabled = !busy && email.isNotBlank() && password.isNotEmpty(), onClick = {
            perform {
                val user = auth.signInWithEmailAndPassword(email.trim(), password).await().user ?: error("تعذر تسجيل الدخول")
                password = ""
                ready = user.isEmailVerified
                if (!ready) message = "أكد بريدك الإلكتروني أولاً."
            }
        }) { Text("تسجيل الدخول") }
        TextButton(enabled = !busy, onClick = { perform {
            val user = auth.currentUser ?: error("سجل الدخول أولاً")
            user.reload().await()
            val verified = auth.currentUser?.let { !it.isAnonymous && it.isEmailVerified } == true
            if (verified) auth.currentUser?.getIdToken(true)?.await()
            ready = verified
            if (ready) message = ""
            else message = "لم يتم تأكيد البريد بعد."
        } }) { Text("تحقق من تأكيد البريد") }
        TextButton(enabled = !busy && auth.currentUser?.isAnonymous == false, onClick = { perform {
            auth.currentUser?.sendEmailVerification()?.await()
            message = "أعيد إرسال رابط التأكيد."
        } }) { Text("إعادة إرسال التأكيد") }
        TextButton(enabled = !busy && email.isNotBlank(), onClick = { perform {
            auth.sendPasswordResetEmail(email.trim()).await()
            message = "إذا كان الحساب موجوداً، تحقق من بريدك."
        } }) { Text("نسيت كلمة المرور") }
        if (busy) LinearProgressIndicator()
        Text(message)
    }
}
