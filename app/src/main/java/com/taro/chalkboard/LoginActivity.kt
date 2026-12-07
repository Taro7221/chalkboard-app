package com.taro.chalkboard

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)
        title = getString(R.string.app_name)

        val name = findViewById<EditText>(R.id.input_name)
        val email = findViewById<EditText>(R.id.input_email)
        val password = findViewById<EditText>(R.id.input_password)
        val error = findViewById<TextView>(R.id.text_error)
        val loginBtn = findViewById<Button>(R.id.btn_login)
        val registerBtn = findViewById<Button>(R.id.btn_register)

        fun go(block: suspend () -> Unit) {
            error.visibility = View.GONE
            loginBtn.isEnabled = false
            registerBtn.isEnabled = false
            lifecycleScope.launch {
                try {
                    block()
                    startActivity(Intent(this@LoginActivity, MainActivity::class.java))
                    finish()
                } catch (e: Exception) {
                    error.text = friendlyError(e)
                    error.visibility = View.VISIBLE
                } finally {
                    loginBtn.isEnabled = true
                    registerBtn.isEnabled = true
                }
            }
        }

        loginBtn.setOnClickListener {
            val e = email.text.toString().trim()
            val p = password.text.toString()
            if (e.isEmpty() || p.isEmpty()) {
                error.text = "請輸入 Email 和密碼"
                error.visibility = View.VISIBLE
                return@setOnClickListener
            }
            go { Repo.login(e, p) }
        }

        registerBtn.setOnClickListener {
            val n = name.text.toString().trim()
            val e = email.text.toString().trim()
            val p = password.text.toString()
            if (n.isEmpty() || e.isEmpty() || p.length < 6) {
                error.text = "註冊需要填暱稱、Email，密碼至少 6 個字"
                error.visibility = View.VISIBLE
                return@setOnClickListener
            }
            go { Repo.register(e, p, n) }
        }
    }

    private fun friendlyError(e: Exception): String {
        val msg = e.message ?: e.toString()
        return when {
            "password is invalid" in msg || "INVALID_LOGIN_CREDENTIALS" in msg ||
                "credential is incorrect" in msg -> "Email 或密碼不對"
            "no user record" in msg -> "這個 Email 還沒註冊"
            "already in use" in msg -> "這個 Email 已經註冊過了，請直接登入"
            "badly formatted" in msg -> "Email 格式不對"
            "network" in msg.lowercase() -> "連不上網路，請檢查連線"
            else -> "發生錯誤：$msg"
        }
    }
}
