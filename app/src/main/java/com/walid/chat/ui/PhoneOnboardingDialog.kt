package com.walid.chat.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.walid.chat.data.repository.ImiApiClient
import com.walid.chat.data.repository.ImiApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Locale

internal fun validPhone(input: String, country: String): String? {
    val util = PhoneNumberUtil.getInstance()
    val text = input.trim().map { it.digitToIntOrNull()?.digitToChar() ?: it }.joinToString("")
    if (text.length !in 4..36 || !text.matches(Regex("[+]?[0-9 ()-]+"))) return null
    val parsed = runCatching { util.parse(text.replaceFirst(Regex("^00"), "+"), country) }.getOrNull() ?: return null
    if (!util.isValidNumberForRegion(parsed, country)) return null
    return util.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
}

internal suspend fun phoneRequest(uid: String, action: String, args: Map<String, Any> = emptyMap()): JsonObject {
    val auth = FirebaseAuth.getInstance()
    val user = auth.currentUser?.takeIf { it.uid == uid } ?: error("انتهت الجلسة")
    val result = ImiApiClient().postWithTokenRefresh(
        "/api/v1/contacts/phone", Gson().toJson(args + ("action" to action))
    ) { refresh ->
        check(auth.currentUser?.uid == uid)
        user.getIdToken(refresh).await().token
    }
    check(auth.currentUser?.uid == uid)
    return result
}

internal fun JsonObject.boundPhoneLabel(): String {
    if (get("locked")?.asBoolean != true) return ""
    val last = get("last")?.asString.orEmpty()
    return if (last.isEmpty()) "رقم مرتبط" else "•••• $last"
}

@Composable
internal fun PhoneOnboardingDialog(uid: String, email: String, onLabel: (String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var info by remember(uid) { mutableStateOf<JsonObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("MA") }
    var phone by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(false) }
    val number = remember(phone,country) { validPhone(phone,country) }
    val reference = info?.get("reference")?.takeUnless { it.isJsonNull }?.asString
    val verified = info?.get("verified")?.asBoolean == true
    val visible = info?.get("visible")?.asBoolean == true
    val locked = info?.get("locked")?.asBoolean == true
    fun submit(action: String = "status", args: Map<String,Any> = emptyMap()) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                if (action != "status") {
                    phoneRequest(uid,action,args)
                    info = null
                    phone = ""; repeated = ""; consent = false
                }
                val status = phoneRequest(uid,"status")
                info = status
                onLabel(status.boundPhoneLabel())
                status.get("country")?.asString?.takeIf { iso -> iso in PhoneNumberUtil.getInstance().supportedRegions }?.let { country = it }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                message = (e as? ImiApiException)?.message ?: "تعذّر الوصول إلى خدمة الهاتف. أعد تحميل الحالة."
            } finally { busy = false }
        }
    }
    LaunchedEffect(uid) { submit() }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("رقم الهاتف المرتبط بحسابك") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(email)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (locked) Text(info?.boundPhoneLabel().orEmpty() + " · رقم ثابت لا يمكن تغييره")
                when {
                    verified -> {
                        Text(if (visible) "رقم معتمد. يمكن العثور عليك بالرقم الكامل." else "رقم معتمد ومخفي من البحث.")
                        TextButton(enabled=!busy,onClick={submit("visibility",mapOf("visible" to !visible))}) {
                            Text(if (visible) "إخفائي من البحث بالرقم" else "إظهاري في البحث بالرقم")
                        }
                    }
                    reference != null -> {
                        Text("بانتظار مراجعة المشرف. اعرض المرجع مع دليل تحكمك بالخط خلال 24 ساعة. المرجع وحده لا يثبت الملكية.")
                        SelectionContainer { Text(reference) }
                        TextButton(onClick={submit()},enabled=!busy) { Text("تحديث الحالة") }
                    }
                    info == null -> if (!busy) TextButton(onClick={submit()}) { Text("إعادة المحاولة") }
                    info?.get("enabled")?.asBoolean != true -> Text("يلزم إعداد دليل الهاتف على الخادم.")
                    else -> {
                        if (locked) Text("جدّد المراجعة بالرقم نفسه فقط.")
                        PhoneCountry(country,!busy) { country=it; consent=false; repeated="" }
                        OutlinedTextField(phone,{phone=it.take(36);repeated="";consent=false},
                            enabled=!busy,label={Text("رقم الهاتف")},singleLine=true,
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),
                            modifier=Modifier.testTag("phone_onboarding_input"))
                        if(number!=null) Text("‎$number")
                        OutlinedTextField(repeated,{repeated=it.take(36); consent=false},
                            enabled=!busy,label={Text("أعد إدخال الرقم")},singleLine=true,
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone))
                        Row {
                            Checkbox(consent,{consent=it},enabled=!busy)
                            Text("أوافق على تثبيت الرقم لهذا البريد دون إمكانية تغييره، وعلى الظهور في البحث بعد مراجعة المشرف.")
                        }
                        Button(enabled=consent&&!busy,onClick={
                            if(number==null || validPhone(repeated,country)!=number) message="تأكد من الدولة وتطابق الرقمين."
                            else submit("request",mapOf("phone" to number,"country" to country,"consent" to true))
                        },modifier=Modifier.testTag("phone_onboarding_save_button")) {
                            Text(if(locked) "تجديد الطلب" else "تثبيت الرقم وطلب المراجعة")
                        }
                    }
                }
                if(message.isNotBlank()) Text(message,color=MaterialTheme.colorScheme.error)
            }
        },
        confirmButton={TextButton(onClick=onClose,enabled=!busy,modifier=Modifier.testTag("phone_onboarding_skip_button")) { Text("إغلاق") }}
    )
}

@Composable
internal fun PhoneCountry(country: String, enabled: Boolean, select: (String)->Unit) {
    var menu by remember { mutableStateOf(false) }
    val countries = remember {
        val util = PhoneNumberUtil.getInstance()
        util.supportedRegions.map { iso ->
            iso to (Locale("",iso).getDisplayCountry(Locale("ar")) + " ‎+" + util.getCountryCodeForRegion(iso))
        }.sortedBy { it.second }
    }
    Box {
        TextButton(enabled=enabled,onClick={menu=true}) {
            Text(countries.first { it.first==country }.second+" ▾")
        }
        if (menu) DropdownMenu(expanded=true,onDismissRequest={menu=false},modifier=Modifier.heightIn(max=300.dp)) {
            countries.forEach { (iso,label) ->
                DropdownMenuItem(text={Text(label)},onClick={ select(iso); menu=false })
            }
        }
    }
}
