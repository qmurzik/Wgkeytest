package com.wireguard.android.pairing

import android.app.Dialog
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.wireguard.android.R
import com.wireguard.android.fragment.TunnelListFragment
import com.wireguard.android.util.*
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Only transfers a WGKeyBot key. VK login stays on VK's own WebView page. */
class TvPairingDialog: DialogFragment() {
    private lateinit var qr: ImageView
    private lateinit var status: TextView
    private lateinit var renew: AppCompatButton
    private var bitmap: Bitmap?=null
    private var relay: PairingRelay?=null
    private var crypto: PairingCrypto?=null
    private var job: Job?=null
    private var confirmation: AlertDialog?=null
    private var applying=false
    private var completed=false
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val c=requireContext()
        fun label(value: String,size: Float)=TextView(c).apply {text=value;textSize=size;setTextColor(c.getColor(R.color.wgk_on_surface));setPadding(0,dp(8),0,dp(8))}
        val row=LinearLayout(c).apply {orientation=LinearLayout.HORIZONTAL;setPadding(dp(32),dp(24),dp(32),dp(24));setBackgroundColor(c.getColor(R.color.wgk_background))}
        val left=LinearLayout(c).apply {orientation=LinearLayout.VERTICAL}
        val right=LinearLayout(c).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(24),0,0,0)}
        row.addView(left,LinearLayout.LayoutParams(0,-2,1f));row.addView(right,LinearLayout.LayoutParams(0,-2,1f))
        left.addView(label(getString(R.string.wgkt_pair_title),26f));left.addView(label(getString(R.string.wgkt_pair_help),18f))
        qr=ImageView(c).apply {contentDescription=getString(R.string.wgkt_pair);setBackgroundColor(android.graphics.Color.WHITE)}
        left.addView(qr,LinearLayout.LayoutParams(dp(240),dp(240)))
        status=label("",22f);right.addView(status)
        fun button(label: Int,click: () -> Unit)=AppCompatButton(c).apply {setText(label);tvRemoteFocus();setOnClickListener {click()};right.addView(this,LinearLayout.LayoutParams(-1,-2))}
        renew=button(R.string.wgkt_pair_renew) {start()}
        button(R.string.wgkt_manual) {dismiss();(parentFragment as? TunnelListFragment)?.showTvManualInput()}
        button(android.R.string.cancel) {dismiss()}
        return Dialog(c).apply {setContentView(ScrollView(c).apply {addView(row)})}
    }
    override fun onStart() {
        super.onStart();dialog?.window?.apply {setLayout(-1,-1);addFlags(WindowManager.LayoutParams.FLAG_SECURE)}
        renew.requestFocus();if(!applying)start()
    }
    private fun start() {
        stop();completed=false;status.setText(R.string.wgkt_pair_loading)
        job=lifecycleScope.launch {
            val r=runCatching {PairingRelay()}.getOrNull() ?: run {status.setText(R.string.wgkt_pair_network);return@launch}
            relay=r;val key=PairingCrypto().also {crypto=it}
            try {
                withContext(Dispatchers.IO) {r.create()}
                val deadline=SystemClock.elapsedRealtime()+120000
                bitmap=withContext(Dispatchers.Default) {
                    val m=QRCodeWriter().encode(r.url(key.publicKey),BarcodeFormat.QR_CODE,512,512,mapOf(EncodeHintType.MARGIN to 4))
                    Bitmap.createBitmap(512,512,Bitmap.Config.RGB_565).apply {for(y in 0 until 512)for(x in 0 until 512)setPixel(x,y,if(m[x,y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)}
                }
                qr.setImageBitmap(bitmap)
                while(SystemClock.elapsedRealtime()<deadline) {
                    status.text=getString(R.string.wgkt_pair_wait,((deadline-SystemClock.elapsedRealtime())/1000).toInt())
                    val message=withContext(Dispatchers.IO) {r.poll()}
                    if(SystemClock.elapsedRealtime()>=deadline)break
                    message.optJSONObject("envelope")?.let {clearQr();confirmAndImport(r,key,it,deadline);return@launch}
                    delay(1000)
                }
                key.clear();clearQr();status.setText(R.string.wgkt_pair_expired)
            } catch(e: CancellationException) {throw e}
            catch(_: Exception) {key.clear();clearQr();status.setText(R.string.wgkt_pair_network)}
        }
    }
    private suspend fun confirmAndImport(r: PairingRelay,key: PairingCrypto,envelope: org.json.JSONObject,deadline: Long) {
        val accepted=withTimeoutOrNull((deadline-SystemClock.elapsedRealtime()).coerceAtLeast(1)) {
            suspendCancellableCoroutine<Boolean> {result ->
                confirmation=AlertDialog.Builder(requireContext()).setTitle(R.string.wgkt_pair_confirm).setMessage(R.string.wgkt_pair_confirm_help)
                    .setPositiveButton(android.R.string.ok) {_,_ -> if(result.isActive)result.resumeWith(Result.success(true))}
                    .setNegativeButton(android.R.string.cancel) {_,_ -> if(result.isActive)result.resumeWith(Result.success(false))}
                    .setOnCancelListener {if(result.isActive)result.resumeWith(Result.success(false))}
                    .create().also {it.show();it.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()}
                result.invokeOnCancellation {confirmation?.dismiss()}
            }
        }==true
        confirmation=null
        if(!accepted||SystemClock.elapsedRealtime()>=deadline) {
            key.clear();withContext(Dispatchers.IO) {runCatching {r.result("cancelled")}};completed=true;status.setText(R.string.wgkt_pair_expired);return
        }
        val target=parentFragment as? TunnelListFragment ?: return
        val auth=AuthStore.getInstance(requireContext())
        applying=true;isCancelable=false;renew.isEnabled=false;status.setText(R.string.wgkt_pair_loading)
        var error: Exception?=null;var expired=false
        // The user approved a one-time key: finish persistence even if HOME closes the view.
        withContext(NonCancellable) {
            var code="done"
            try {
                val prepared=withContext(Dispatchers.IO) {
                    r.confirm();val bytes=key.decrypt(r.session,envelope.getString("pk"),envelope.getString("nonce"),envelope.getString("ciphertext"))
                    try {ConnectionImport.prepare(Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString())}
                    finally {bytes.fill(0);key.clear()}
                }
                target.applyConnection(prepared,auth)
                if(auth.isSubscriptionExpired()) {expired=true;code="expired_subscription"}
            } catch(e: Exception) {
                error=e;code=when(e) {
                    is ConnectionLink.InvalidLinkException,is ApiClient.InvalidTokenException -> "invalid"
                    is ApiClient.UnauthorizedException -> "unauthorized"
                    is ConnectionImport.FetchException -> "network"
                    is ApiClient.HttpException -> if(e.statusCode==404) "invalid" else "failed"
                    else -> "failed"
                }
            } finally {key.clear()}
            withContext(Dispatchers.IO) {runCatching {r.result(code)}};completed=true;applying=false
        }
        if(!isAdded)return
        isCancelable=true;renew.isEnabled=true
        status.text=error?.let {ConnectionImportErrors.message(requireContext(),it)} ?: getString(if(expired) R.string.wgk_expired_subtitle else R.string.wgkt_pair_done)
        if(error==null) {delay(1200);if(isAdded)dismiss()}
    }
    private fun clearQr() {qr.setImageDrawable(null);bitmap?.recycle();bitmap=null}
    private fun stop() {
        if(applying)return
        job?.cancel();job=null;confirmation?.dismiss();confirmation=null;crypto?.clear();crypto=null
        val old=relay;relay=null
        if(old!=null&&!completed)(parentFragment?.lifecycleScope ?: lifecycleScope).launch(Dispatchers.IO) {runCatching {old.cancel()}}
        if(::qr.isInitialized)clearQr()
    }
    override fun onStop() {stop();super.onStop()}
    private fun dp(value: Int)=(value*resources.displayMetrics.density).toInt()
}
