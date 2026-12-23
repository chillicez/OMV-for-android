package com.omvapp.android

import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** 添加或编辑单个 NAS 服务器及其账户列表。 */
class ServerEditActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SERVER_ID = "server_id"
        private const val STATE_SERVER_ID = "state_server_id"
        private const val STATE_ACCOUNTS = "state_accounts"
        private const val STATE_TYPE = "state_type"
    }

    private val repo by lazy { ServerRepository.get(this) }
    private val io = Executors.newSingleThreadExecutor()
    private val borderlessRipple by lazy {
        TypedValue().also {
            theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true)
        }.resourceId
    }
    private val density by lazy { resources.displayMetrics.density }

    private lateinit var tgServerType: MaterialButtonToggleGroup
    private lateinit var wolSection: View
    private lateinit var etName: TextInputEditText
    private lateinit var tilUrl: TextInputLayout
    private lateinit var etUrl: TextInputEditText
    private lateinit var swTrustSelfSigned: MaterialSwitch
    private lateinit var tilWolMac: TextInputLayout
    private lateinit var etWolMac: TextInputEditText
    private lateinit var tilWolSubnet: TextInputLayout
    private lateinit var etWolSubnet: TextInputEditText
    private lateinit var accountContainer: LinearLayout
    private lateinit var tvNoAccounts: TextView

    private var serverId: String = ServerRepository.newId()
    private val accounts = mutableListOf<Account>()
    private var pendingSaveAfterAccount = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_server_edit)

        val root = findViewById<View>(R.id.root)
        val scroll = (root as? ViewGroup)?.getChildAt(1)
        if (scroll != null) {
            val basePad = dp(16)
            ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
                )
                scroll.updatePadding(
                    left = basePad + bars.left,
                    right = basePad + bars.right,
                    bottom = basePad + bars.bottom
                )
                insets
            }
        }

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { finish() }

        tgServerType = findViewById(R.id.tgServerType)
        wolSection = findViewById(R.id.wolSection)
        etName = findViewById(R.id.etName)
        tilUrl = findViewById(R.id.tilUrl)
        etUrl = findViewById(R.id.etUrl)
        swTrustSelfSigned = findViewById(R.id.swTrustSelfSigned)
        tilWolMac = findViewById(R.id.tilWolMac)
        etWolMac = findViewById(R.id.etWolMac)
        tilWolSubnet = findViewById(R.id.tilWolSubnet)
        etWolSubnet = findViewById(R.id.etWolSubnet)
        accountContainer = findViewById(R.id.accountContainer)
        tvNoAccounts = findViewById(R.id.tvNoAccounts)

        val btnAddAccount = findViewById<MaterialButton>(R.id.btnAddAccount)
        val btnSave = findViewById<MaterialButton>(R.id.btnSave)
        val btnDelete = findViewById<MaterialButton>(R.id.btnDelete)

        tgServerType.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                wolSection.visibility = if (checkedId == R.id.btnTypeOmv) View.VISIBLE else View.GONE
            }
        }

        val existing = repo.server(intent.getStringExtra(EXTRA_SERVER_ID))
        if (savedInstanceState != null) {
            // M1: 旋转屏幕后恢复 serverId、类型与已编辑的账户列表
            serverId = savedInstanceState.getString(STATE_SERVER_ID) ?: serverId
            val type = ServerType.fromName(savedInstanceState.getString(STATE_TYPE))
            toolbar.setTitle(if (existing != null) R.string.title_edit_server else R.string.title_new_server)
            tgServerType.check(if (type == ServerType.OPENWRT) R.id.btnTypeOpenWrt else R.id.btnTypeOmv)
            savedInstanceState.getString(STATE_ACCOUNTS)?.let { raw ->
                try {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val a = arr.getJSONObject(i)
                        accounts.add(Account(a.getString("id"), a.getString("username"), a.getString("encPassword")))
                    }
                } catch (_: Exception) {
                }
            }
            if (existing != null) {
                btnDelete.visibility = View.VISIBLE
                btnDelete.setOnClickListener { confirmDeleteServer(existing) }
            }
        } else if (existing != null) {
            serverId = existing.id
            toolbar.setTitle(R.string.title_edit_server)
            tgServerType.check(if (existing.type == ServerType.OPENWRT) R.id.btnTypeOpenWrt else R.id.btnTypeOmv)
            etName.setText(existing.name)
            etUrl.setText(existing.url)
            swTrustSelfSigned.isChecked = existing.trustSelfSigned
            etWolMac.setText(existing.wolMac)
            etWolSubnet.setText(existing.wolSubnetMask)
            accounts.addAll(existing.accounts)
            btnDelete.visibility = View.VISIBLE
            btnDelete.setOnClickListener { confirmDeleteServer(existing) }
        } else {
            toolbar.setTitle(R.string.title_new_server)
            tgServerType.check(R.id.btnTypeOmv)
        }
        wolSection.visibility = if (currentType() == ServerType.OMV) View.VISIBLE else View.GONE

        btnAddAccount.setOnClickListener {
            pendingSaveAfterAccount = false
            showAccountDialog(null)
        }
        btnSave.setOnClickListener { save() }

        renderAccounts()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_SERVER_ID, serverId)
        outState.putString(STATE_TYPE, currentType().name)
        val arr = JSONArray()
        accounts.forEach { a ->
            arr.put(JSONObject().apply {
                put("id", a.id)
                put("username", a.username)
                put("encPassword", a.encPassword)
            })
        }
        outState.putString(STATE_ACCOUNTS, arr.toString())
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    private fun renderAccounts() {
        accountContainer.removeAllViews()
        tvNoAccounts.visibility = if (accounts.isEmpty()) View.VISIBLE else View.GONE

        val outline = MaterialColors.getColor(accountContainer, com.google.android.material.R.attr.colorOutlineVariant)
        val iconColor = MaterialColors.getColor(accountContainer, com.google.android.material.R.attr.colorOnSurfaceVariant)

        accounts.forEachIndexed { idx, acc ->
            val card = MaterialCardView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                radius = dp(10).toFloat()
                strokeWidth = dp(1)
                strokeColor = outline
                cardElevation = 0f
                isClickable = true
                setOnClickListener { showAccountDialog(idx) }
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(8), dp(6), dp(8))
            }
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_account)
                setColorFilter(iconColor)
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(12) }
            })
            row.addView(TextView(this).apply {
                text = acc.username
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(iconButton(R.drawable.ic_edit, getString(R.string.edit)) {
                showAccountDialog(idx)
            })
            row.addView(iconButton(R.drawable.ic_delete, getString(R.string.delete)) {
                MaterialAlertDialogBuilder(this)
                    .setMessage(getString(R.string.confirm_delete_account, acc.username))
                    .setPositiveButton(R.string.delete) { _, _ ->
                        accounts.removeAt(idx)
                        renderAccounts()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            })

            card.addView(row)
            accountContainer.addView(card)
        }
    }

    /** 添加或编辑账户的弹窗，支持直接“测试登录”。 */
    private fun showAccountDialog(editIndex: Int?) {
        val existing = editIndex?.let { accounts[it] }
        val view = layoutInflater.inflate(R.layout.dialog_account, null)
        val tilUser = view.findViewById<TextInputLayout>(R.id.tilUsername)
        val etUser = view.findViewById<TextInputEditText>(R.id.etUsername)
        val tilPass = view.findViewById<TextInputLayout>(R.id.tilPassword)
        val etPass = view.findViewById<TextInputEditText>(R.id.etPassword)
        val tvTest = view.findViewById<TextView>(R.id.tvTestResult)

        if (existing != null) {
            etUser.setText(existing.username)
            tilPass.hint = getString(R.string.password_keep_hint)
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) R.string.add_account else R.string.edit)
            .setView(view)
            .setPositiveButton(R.string.save, null)
            .setNeutralButton(R.string.test_login, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            val btnOk = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val btnTest = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)

            btnOk.setOnClickListener {
                tilUser.error = null
                tilPass.error = null
                val user = etUser.text?.toString()?.trim().orEmpty()
                val pass = etPass.text?.toString().orEmpty()
                if (user.isEmpty()) {
                    tilUser.error = getString(R.string.err_username)
                    return@setOnClickListener
                }
                if (existing == null && pass.isEmpty()) {
                    tilPass.error = getString(R.string.err_password)
                    return@setOnClickListener
                }
                val id = existing?.id ?: ServerRepository.newId()
                btnOk.isEnabled = false
                btnTest.isEnabled = false
                io.execute {
                    val encResult = try {
                        val enc = if (pass.isNotEmpty()) {
                            CryptoManager.encrypt(pass, id)
                        } else {
                            existing!!.encPassword
                        }
                        Result.success(enc)
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                    runOnUiThread {
                        if (!dialog.isShowing || isDestroyed) return@runOnUiThread
                        btnOk.isEnabled = true
                        btnTest.isEnabled = true
                        encResult.fold(
                            onSuccess = { enc ->
                                val updated = Account(id = id, username = user, encPassword = enc)
                                if (editIndex != null) accounts[editIndex] = updated else accounts.add(updated)
                                renderAccounts()
                                dialog.dismiss()
                                if (pendingSaveAfterAccount) {
                                    pendingSaveAfterAccount = false
                                    save()
                                }
                            },
                            onFailure = { err ->
                                tilPass.error = err.localizedMessage ?: getString(R.string.decrypt_failed)
                            }
                        )
                    }
                }
            }

            btnTest.setOnClickListener {
                tilUser.error = null
                tilPass.error = null
                val normalized = ServerRepository.normalizeUrl(etUrl.text?.toString().orEmpty())
                if (normalized == null) {
                    tvTest.visibility = View.VISIBLE
                    tvTest.text = getString(R.string.err_url)
                    return@setOnClickListener
                }
                val user = etUser.text?.toString()?.trim().orEmpty()
                if (user.isEmpty()) {
                    tilUser.error = getString(R.string.err_username)
                    return@setOnClickListener
                }
                val typedPass = etPass.text?.toString().orEmpty()
                if (typedPass.isEmpty() && existing == null) {
                    tilPass.error = getString(R.string.err_password)
                    return@setOnClickListener
                }

                tvTest.visibility = View.VISIBLE
                tvTest.text = getString(R.string.testing)
                btnTest.isEnabled = false
                val selectedType = currentType()
                val probeServer = Server(
                    id = serverId,
                    name = etName.text?.toString()?.trim().orEmpty(),
                    url = normalized,
                    trustSelfSigned = swTrustSelfSigned.isChecked,
                    accounts = emptyList(),
                    type = selectedType,
                )
                io.execute {
                    val passwordToUse = when {
                        typedPass.isNotEmpty() -> typedPass
                        existing != null -> try {
                            CryptoManager.decrypt(existing.encPassword, existing.id)
                        } catch (_: Exception) {
                            runOnUiThread {
                                if (!dialog.isShowing || isDestroyed) return@runOnUiThread
                                btnTest.isEnabled = true
                                tvTest.text = getString(R.string.decrypt_failed)
                            }
                            return@execute
                        }
                        else -> return@execute
                    }
                    val res = if (selectedType == ServerType.OPENWRT) {
                        OpenWrtAuth.testLogin(probeServer, user, passwordToUse)
                    } else {
                        OmvAuth.login(probeServer, user, passwordToUse)
                    }
                    runOnUiThread {
                        if (!dialog.isShowing || isDestroyed) return@runOnUiThread
                        btnTest.isEnabled = true
                        tvTest.text = when (res) {
                            is OmvAuth.Result.Success -> getString(R.string.test_ok, res.username)
                            is OmvAuth.Result.Failure -> getString(R.string.test_fail, res.message)
                        }
                    }
                }
            }
        }
        dialog.setOnCancelListener { pendingSaveAfterAccount = false }
        dialog.show()
    }

    private fun save() {
        tilUrl.error = null
        tilWolMac.error = null
        tilWolSubnet.error = null

        val normalized = ServerRepository.normalizeUrl(etUrl.text?.toString().orEmpty())
        if (normalized == null) {
            tilUrl.error = getString(R.string.err_url)
            return
        }
        if (accounts.isEmpty()) {
            Toast.makeText(this, R.string.err_need_account, Toast.LENGTH_SHORT).show()
            pendingSaveAfterAccount = true
            showAccountDialog(null)
            return
        }

        val selectedType = currentType()
        val isOmv = selectedType == ServerType.OMV
        val mac = if (isOmv) etWolMac.text?.toString()?.trim().orEmpty() else ""
        val subnet = if (isOmv) etWolSubnet.text?.toString()?.trim().orEmpty() else ""
        val hasMac = mac.isNotEmpty()
        val hasSubnet = subnet.isNotEmpty()

        if (hasMac && !WolSender.isValidMac(mac)) {
            tilWolMac.error = getString(R.string.err_wol_mac)
            return
        }
        if (hasSubnet && !WolSender.isValidSubnetMask(subnet)) {
            tilWolSubnet.error = getString(R.string.err_wol_subnet)
            return
        }

        val doSave = {
            val server = Server(
                id = serverId,
                name = etName.text?.toString()?.trim().orEmpty(),
                url = normalized,
                trustSelfSigned = swTrustSelfSigned.isChecked,
                accounts = accounts.toList(),
                type = selectedType,
                wolMac = mac,
                wolSubnetMask = subnet,
            )
            repo.saveServer(server)
            finish()
        }

        // 只配置了远程唤醒的其中一项时，提醒用户远程唤醒信息不完整，询问是否继续
        if (isOmv && (hasMac xor hasSubnet)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.wol_incomplete_title)
                .setMessage(R.string.wol_incomplete_msg)
                .setPositiveButton(R.string.continue_save) { _, _ -> doSave() }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }

        doSave()
    }

    private fun currentType(): ServerType =
        if (tgServerType.checkedButtonId == R.id.btnTypeOpenWrt) ServerType.OPENWRT else ServerType.OMV

    private fun confirmDeleteServer(s: Server) {
        MaterialAlertDialogBuilder(this)
            .setMessage(getString(R.string.confirm_delete_server, s.displayName))
            .setPositiveButton(R.string.delete) { _, _ ->
                repo.deleteServer(s.id)
                finish()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun iconButton(resId: Int, desc: String, onClick: () -> Unit): ImageButton =
        ImageButton(this).apply {
            setImageResource(resId)
            contentDescription = desc
            setBackgroundResource(borderlessRipple)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            setOnClickListener { onClick() }
        }

    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()
}
