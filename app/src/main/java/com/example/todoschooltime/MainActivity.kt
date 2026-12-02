package com.example.todoschooltime

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.ceil
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private var learningDate: LocalDate = DateHelper.today()
    private val requestTracker = AsyncRequestTracker()
    private val targetCountStore by lazy { TargetCountStore(this) }
    private var currentResult: LearningResult? = null

    private lateinit var rootLayout: LinearLayout
    private lateinit var topNavLayout: LinearLayout
    private lateinit var prevDateButton: TextView
    private lateinit var datePickerButton: TextView
    private lateinit var nextDateButton: TextView
    private lateinit var checkedAtView: TextView
    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var childrenContainer: LinearLayout
    private lateinit var errorView: TextView
    private lateinit var progressBar: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        setupSystemBars()
        updateDateNavUi()

        val savedCredentials = CredentialStore(this).load()
        if (savedCredentials == null) {
            askCredentials()
        } else {
            loadLearningTime(savedCredentials, learningDate)
        }
    }

    override fun onResume() {
        super.onResume()
        updateDateNavUi()
    }

    private fun setupSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun buildUi() {
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        topNavLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        prevDateButton = createNavButton("<") {
            changeLearningDate(learningDate.minusDays(1))
        }

        datePickerButton = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.rgb(17, 17, 17))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            isClickable = true
            isFocusable = true
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                showDatePicker()
            }
        }

        nextDateButton = createNavButton(">") {
            if (DateHelper.canGoNext(learningDate, DateHelper.today())) {
                changeLearningDate(learningDate.plusDays(1))
            }
        }

        topNavLayout.addView(prevDateButton)
        topNavLayout.addView(datePickerButton)
        topNavLayout.addView(nextDateButton)

        checkedAtView = TextView(this).apply {
            text = "확인 중..."
            textSize = 13f
            setTextColor(Color.rgb(140, 140, 140))
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }

        swipeRefreshLayout = SwipeRefreshLayout(this).apply {
            setBackgroundColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
            setOnRefreshListener {
                loadLearningTimeForLearningDate()
            }
        }

        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val contentLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(24))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        progressBar = ProgressBar(this).apply {
            isIndeterminate = true
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                gravity = Gravity.START
                bottomMargin = dp(8)
            }
        }

        childrenContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        errorView = TextView(this).apply {
            visibility = View.GONE
            textSize = 15f
            setTextColor(Color.rgb(176, 0, 32))
            setPadding(0, dp(16), 0, 0)
        }

        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                systemBars.bottom,
            )
            insets
        }

        contentLayout.addView(progressBar)
        contentLayout.addView(childrenContainer)
        contentLayout.addView(errorView)

        scrollView.addView(contentLayout)
        swipeRefreshLayout.addView(scrollView)

        rootLayout.addView(topNavLayout)
        rootLayout.addView(checkedAtView)
        rootLayout.addView(swipeRefreshLayout)

        setContentView(rootLayout)
    }

    private fun updateDateNavUi() {
        val today = DateHelper.today()
        datePickerButton.text = DateHelper.formatDisplayDate(learningDate)
        val canNext = DateHelper.canGoNext(learningDate, today)
        nextDateButton.visibility = if (canNext) View.VISIBLE else View.INVISIBLE
        nextDateButton.isEnabled = canNext
        swipeRefreshLayout.isEnabled = DateHelper.isToday(learningDate, today)
    }

    private fun createNavButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 22f
        setTextColor(Color.rgb(30, 30, 30))
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        gravity = Gravity.CENTER
        minimumWidth = dp(48)
        minimumHeight = dp(48)
        isClickable = true
        isFocusable = true
        setPadding(dp(16), dp(8), dp(16), dp(8))
        setOnClickListener { onClick() }
    }

    private fun changeLearningDate(newDate: LocalDate) {
        learningDate = newDate
        updateDateNavUi()
        loadLearningTimeForLearningDate()
    }

    private fun setNavButtonsEnabled(enabled: Boolean) {
        prevDateButton.isEnabled = enabled
        prevDateButton.alpha = if (enabled) 1.0f else 0.3f

        datePickerButton.isEnabled = enabled
        datePickerButton.alpha = if (enabled) 1.0f else 0.3f

        val canNext = DateHelper.canGoNext(learningDate, DateHelper.today())
        nextDateButton.isEnabled = enabled && canNext
        nextDateButton.alpha = if (enabled && canNext) 1.0f else 0.3f
    }

    private fun showDatePicker() {
        val today = DateHelper.today()
        val dialog = DatePickerDialog(
            this,
            { _, year, month, dayOfMonth ->
                val rawPickedDate = LocalDate.of(year, month + 1, dayOfMonth)
                val pickedDate = if (rawPickedDate.isAfter(today)) today else rawPickedDate
                if (pickedDate != learningDate) {
                    changeLearningDate(pickedDate)
                }
            },
            learningDate.year,
            learningDate.monthValue - 1,
            learningDate.dayOfMonth,
        )
        dialog.datePicker.maxDate = DateHelper.maxDateEpochMillis(today)
        dialog.setButton(DialogInterface.BUTTON_NEUTRAL, "오늘") { d, _ ->
            d.dismiss()
            changeLearningDate(DateHelper.today())
        }
        dialog.show()
    }

    private fun loadLearningTimeForLearningDate() {
        val savedCredentials = CredentialStore(this).load()
        if (savedCredentials == null) {
            if (swipeRefreshLayout.isRefreshing) {
                swipeRefreshLayout.isRefreshing = false
            }
            askCredentials()
        } else {
            loadLearningTime(savedCredentials, learningDate)
        }
    }

    private fun handleAuthCancelled() {
        checkedAtView.text = "확인 취소"
        progressBar.visibility = View.GONE
        swipeRefreshLayout.isRefreshing = false
        setNavButtonsEnabled(true)
    }

    private fun askCredentials(message: String? = null) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(0))
        }

        val emailInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            hint = "토도스쿨 이메일"
            setSingleLine(true)
        }

        val passwordInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "토도스쿨 비밀번호"
            setSingleLine(true)
        }

        container.addView(emailInput)
        container.addView(passwordInput)

        AlertDialog.Builder(this)
            .setTitle("토도스쿨 로그인")
            .setMessage(message ?: "이메일과 비밀번호를 한 번 입력하면 이 기기에 암호화해 저장합니다.")
            .setView(container)
            .setCancelable(false)
            .setPositiveButton("확인") { _, _ ->
                val email = emailInput.text.toString().trim()
                val password = passwordInput.text.toString()
                if (email.isBlank() || password.isBlank()) {
                    handleAuthCancelled()
                } else {
                    val credentials = Credentials(email, password)
                    CredentialStore(this).save(credentials)
                    loadLearningTime(credentials, learningDate)
                }
            }
            .setNegativeButton("취소") { _, _ ->
                handleAuthCancelled()
            }
            .show()
    }

    private fun loadLearningTime(credentials: Credentials, targetDate: LocalDate) {
        val requestId = requestTracker.nextRequestId()

        checkedAtView.text = "확인 중..."
        setNavButtonsEnabled(false)
        progressBar.visibility = if (swipeRefreshLayout.isRefreshing) View.GONE else View.VISIBLE
        childrenContainer.removeAllViews()
        errorView.visibility = View.GONE
        errorView.text = ""

        Thread {
            try {
                val result = TodoSchoolClient().load(credentials.email, credentials.password, targetDate)
                runOnUiThread {
                    if (!requestTracker.isLatest(requestId) || isFinishing || isDestroyed) {
                        return@runOnUiThread
                    }
                    currentResult = result
                    setNavButtonsEnabled(true)
                    progressBar.visibility = View.GONE
                    swipeRefreshLayout.isRefreshing = false
                    checkedAtView.text = result.checkedAt
                    renderChildren(result)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!requestTracker.isLatest(requestId) || isFinishing || isDestroyed) {
                        return@runOnUiThread
                    }
                    setNavButtonsEnabled(true)
                    progressBar.visibility = View.GONE
                    swipeRefreshLayout.isRefreshing = false
                    childrenContainer.removeAllViews()
                    checkedAtView.text = "확인 실패"
                    errorView.visibility = View.VISIBLE
                    errorView.text = "학습시간을 불러오지 못했습니다.\n${e.message ?: e.javaClass.simpleName}"

                    if (e is AuthenticationException) {
                        CredentialStore(this).clear()
                        askCredentials("로그인에 실패했습니다. 이메일과 비밀번호를 다시 입력하세요.")
                    }
                }
            }
        }.start()
    }

    private fun renderChildren(result: LearningResult) {
        val outValue = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)

        childrenContainer.removeAllViews()
        result.children.forEachIndexed { index, child ->
            val cardLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                if (index > 0) {
                    setPadding(0, dp(24), 0, 0)
                }
            }

            // 1행: 아이 이름 + ⚙️ 설정 버튼
            val headerLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }

            val nameView = TextView(this).apply {
                text = child.name
                textSize = 22f
                setTextColor(Color.rgb(17, 17, 17))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(240)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }

            val settingsButton = TextView(this).apply {
                text = "⚙️"
                textSize = 16f
                contentDescription = "${child.name} 목표 설정"
                if (outValue.resourceId != 0) {
                    setBackgroundResource(outValue.resourceId)
                }
                gravity = Gravity.CENTER
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginStart = dp(4)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    showTargetCountDialog(child)
                }
            }

            headerLayout.addView(nameView)
            headerLayout.addView(settingsButton)

            // 2행: ${minutes}분
            val minutesView = TextView(this).apply {
                text = "${child.minutes}분"
                textSize = 26f
                setTextColor(Color.rgb(17, 17, 17))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, dp(4), 0, 0)
            }

            // 3행: 과목 현황 (아이별 1회 목표 개수 조회로 파싱 오버헤드 최적화)
            val childTargets = targetCountStore.getTargetCounts(child.name)
            val statusText = SubjectStatusFormatter.formatStatus(child.subjects) { subjectName ->
                childTargets[subjectName] ?: SubjectStatusFormatter.defaultTargetCount(subjectName)
            }
            val statusView = TextView(this).apply {
                text = colorizeCheckmarks(statusText)
                textSize = 15f
                setTextColor(Color.rgb(80, 80, 80))
                setPadding(0, dp(4), 0, 0)
            }

            cardLayout.addView(headerLayout)
            cardLayout.addView(minutesView)
            if (statusText.isNotEmpty()) {
                cardLayout.addView(statusView)
            }

            childrenContainer.addView(cardLayout)
        }
    }

    private fun colorizeCheckmarks(text: String): CharSequence {
        val checkmark = SubjectStatusFormatter.CHECKMARK
        if (!text.contains(checkmark)) return text
        val spannable = SpannableStringBuilder(text)
        val greenColor = Color.rgb(46, 125, 50)
        var index = text.indexOf(checkmark)
        while (index >= 0) {
            spannable.setSpan(
                ForegroundColorSpan(greenColor),
                index,
                index + checkmark.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            spannable.setSpan(
                StyleSpan(Typeface.BOLD),
                index,
                index + checkmark.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            index = text.indexOf(checkmark, index + checkmark.length)
        }
        return spannable
    }

    private fun showTargetCountDialog(child: ChildLearningInfo) {
        val savedCounts = targetCountStore.getTargetCounts(child.name)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(8))
        }

        val inputFields = mutableMapOf<String, EditText>()

        if (child.subjects.isEmpty()) {
            val emptyNotice = TextView(this).apply {
                text = "구독 중인 과목이 없습니다."
                textSize = 15f
                setTextColor(Color.rgb(100, 100, 100))
                setPadding(0, dp(8), 0, dp(8))
            }
            container.addView(emptyNotice)
        } else {
            child.subjects.forEachIndexed { index, subject ->
                val rowLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }

                val labelView = TextView(this).apply {
                    text = subject.name
                    textSize = 16f
                    setTextColor(Color.rgb(30, 30, 30))
                    layoutParams = LinearLayout.LayoutParams(
                        dp(56),
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                }

                val defaultTarget = SubjectStatusFormatter.defaultTargetCount(subject.name)
                val savedTarget = savedCounts[subject.name]

                val isLast = index == child.subjects.size - 1
                val editInput = EditText(this).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER
                    filters = arrayOf(InputFilter.LengthFilter(2))
                    imeOptions = if (isLast) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT
                    hint = defaultTarget.toString()
                    if (savedTarget != null) {
                        setText(savedTarget.toString())
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f,
                    )
                }

                inputFields[subject.name] = editInput
                rowLayout.addView(labelView)
                rowLayout.addView(editInput)
                container.addView(rowLayout)
            }
        }

        val dialogScrollView = ScrollView(this).apply {
            isFillViewport = true
            addView(container)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("${child.name} 목표 설정")
            .setView(dialogScrollView)
            .setPositiveButton("저장", null)
            .setNegativeButton("취소", null)
            .create()

        dialog.show()

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val newTargets = mutableMapOf<String, Int>()
            for ((subjectName, editText) in inputFields) {
                val text = editText.text.toString()
                val parsed = TargetCountValidator.parse(text)
                if (parsed == null) {
                    Toast.makeText(this, "0부터 99까지의 숫자를 입력해주세요.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                newTargets[subjectName] = parsed
            }

            targetCountStore.saveTargetCounts(child.name, newTargets)
            currentResult?.let { renderChildren(it) }
            dialog.dismiss()
        }
    }
}

private data class Credentials(
    val email: String,
    val password: String,
)

private class TodoSchoolClient {
    private data class Subject(
        val name: String,
        val usersPath: String,
        val reportPath: String,
    )

    private val subjects = listOf(
        Subject("한글", "/v4/todohangeul/user", "/v4/todoschool/report/daily/hangeul"),
        Subject("수학", "/v4/math/user", "/v4/todoschool/report/daily/math"),
        Subject("영어", "/v4/english/user", "/v4/todoschool/report/daily/english"),
    )

    fun load(email: String, password: String, date: LocalDate = DateHelper.today()): LearningResult {
        val login = signIn(email, password)
        val token = login.optString("authToken").ifBlank { login.optString("sessionId") }
        if (token.isBlank()) throw AuthenticationException("로그인 토큰을 받지 못했습니다.")

        val accountId = login.opt("accountId")
            ?: throw IllegalStateException("accountId를 받지 못했습니다.")
        val yyyymmdd = DateHelper.toYyyyMmDd(date)
        val checkedAt = DateHelper.formatCheckedAt(DateHelper.nowZoned())

        val totals = LinkedHashMap<String, Long>()
        val subjectsByChild = LinkedHashMap<String, MutableList<SubjectProgress>>()
        val childOrder = mutableListOf<String>()

        subjects.forEach { subject ->
            val users = post(
                path = subject.usersPath,
                body = JSONObject().put("user", JSONObject().put("accountId", accountId)),
                token = token,
            ) as? JSONArray ?: throw IllegalStateException("${subject.name}: 아이 목록 형식이 예상과 다릅니다.")

            for (i in 0 until users.length()) {
                val user = users.getJSONObject(i)
                val userName = user.optString("name").trim()
                if (userName.isBlank()) continue

                if (!TodoSchoolDataParser.isSubscribed(user)) {
                    continue
                }

                val userId = user.optString("userId").ifBlank { user.opt("userId")?.toString().orEmpty() }

                if (userName !in childOrder) {
                    childOrder.add(userName)
                }

                val report = post(
                    path = subject.reportPath,
                    body = JSONObject()
                        .put("userId", userId)
                        .put("yyyymmdd", yyyymmdd)
                        .put("languageCode", "ko"),
                    token = token,
                ) as? JSONObject

                val seconds = ReportParser.extractLearningSeconds(report)
                val progress = TodoSchoolDataParser.parseSubjectProgress(subject.name, user, report)

                totals[userName] = (totals[userName] ?: 0L) + seconds
                if (progress != null) {
                    subjectsByChild.getOrPut(userName) { mutableListOf() }.add(progress)
                }
            }
        }

        val names = childOrder.distinct()
        if (names.isEmpty()) throw IllegalStateException("아이 정보를 찾지 못했습니다.")

        val children = names.map { name ->
            val minutes = ceil((totals[name] ?: 0L) / 60.0).toInt()
            val subjectList = subjectsByChild[name] ?: emptyList()
            ChildLearningInfo(name = name, minutes = minutes, subjects = subjectList)
        }

        return LearningResult(checkedAt, children)
    }

    private fun signIn(email: String, password: String): JSONObject {
        val body = JSONObject()
            .put("accountType", "personal")
            .put("getSessionId", true)
            .put("product", "todoschool")
            .put("packageName", "com.enuma.todoschool")
            .put("fromWeb", true)
            .put("countryCode", "ko")
            .put("email", email)
            .put("password", password)

        try {
            return post(SIGNIN_PATH, body, null) as? JSONObject
                ?: throw AuthenticationException("로그인 응답 형식이 예상과 다릅니다.")
        } catch (e: HttpException) {
            if (e.statusCode == 401 || e.statusCode == 403) {
                throw AuthenticationException("이메일 또는 비밀번호가 맞지 않습니다.")
            }
            throw e
        }
    }

    private fun post(path: String, body: JSONObject, token: String?): Any? {
        val connection = (URL(API_BASE + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("Content-Type", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
        }

        try {
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(body.toString()) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (code !in 200..299) throw HttpException(code, "$path: HTTP $code")

            val json = JSONObject(responseText)
            if (!json.optBoolean("result", false)) {
                if (path == SIGNIN_PATH) throw AuthenticationException("로그인에 실패했습니다.")
                return null
            }
            return json.opt("data")
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val API_BASE = "https://api.todomath.com"

        // post()가 이 경로로 로그인 실패를 판별하므로, 호출부와 비교부가 반드시 같은 값을 써야 한다.
        private const val SIGNIN_PATH = "/v4/account/signin"
    }
}

private class HttpException(
    val statusCode: Int,
    message: String,
) : Exception(message)

private class AuthenticationException(message: String) : Exception(message)

private class CredentialStore(private val activity: Activity) {
    private val prefs = activity.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)

    fun save(credentials: Credentials) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val json = JSONObject().apply {
            put("email", credentials.email)
            put("password", credentials.password)
        }.toString()
        val encrypted = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(KEY_IV, android.util.Base64.encodeToString(cipher.iv, android.util.Base64.NO_WRAP))
            .putString(KEY_CIPHERTEXT, android.util.Base64.encodeToString(encrypted, android.util.Base64.NO_WRAP))
            .apply()
    }

    fun load(): Credentials? {
        val ivText = prefs.getString(KEY_IV, null) ?: return null
        val encryptedText = prefs.getString(KEY_CIPHERTEXT, null) ?: return null

        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = android.util.Base64.decode(ivText, android.util.Base64.NO_WRAP)
            val encrypted = android.util.Base64.decode(encryptedText, android.util.Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            val jsonString = String(cipher.doFinal(encrypted), Charsets.UTF_8)
            val json = JSONObject(jsonString)
            val email = json.optString("email")
            val password = json.optString("password")
            if (email.isNotBlank() && password.isNotBlank()) {
                Credentials(email, password)
            } else {
                null
            }
        } catch (_: Exception) {
            clear()
            null
        }
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        keyGenerator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return keyGenerator.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "credentials"
        private const val KEY_ALIAS = "todoschool_learning_time_credentials"
        private const val KEY_IV = "credentials_iv"
        private const val KEY_CIPHERTEXT = "credentials_ciphertext"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
