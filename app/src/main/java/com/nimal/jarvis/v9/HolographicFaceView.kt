// 1. Class level එකේ (statusText ළඟ) මේක දාන්න:
private lateinit var faceView: HolographicFaceView

// 2. onCreate() ඇතුළේ පරණ ImageView faceView එක වෙනුවට මේක දාන්න:
faceView = HolographicFaceView(this).apply {
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, 460
    ).apply {
        setMargins(0, 8, 0, 8)
    }
}

// 3. inputRow එකේ buttons තුනට පොඩි width එකක් දෙන්න (එතකොට "ටයිප් කරන්න..." කොටුව පළල් වෙයි):
val btnParams = LinearLayout.LayoutParams(120, LinearLayout.LayoutParams.WRAP_CONTENT)
micBtn.layoutParams = btnParams
sendBtn.layoutParams = btnParams
stopBtn.layoutParams = btnParams
