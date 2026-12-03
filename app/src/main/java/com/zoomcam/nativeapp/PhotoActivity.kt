package com.zoomcam.nativeapp

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class PhotoActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(0xff101216.toInt()); setPadding(16,16,16,16) }
        val image = ImageView(this).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER }
        val path = intent.getStringExtra("path")
        if (path != null) image.setImageBitmap(BitmapFactory.decodeFile(path))
        root.addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(TextView(this).apply { text = "SAVED • PICTURES/ZOOMCAM"; setTextColor(-1); textSize = 13f; gravity = Gravity.CENTER; setPadding(0,18,0,12) })
        root.addView(TextView(this).apply { text = "CLOSE"; setTextColor(0xffa8d5ff.toInt()); gravity = Gravity.CENTER; setPadding(20,16,20,16); setOnClickListener { finish() } })
        setContentView(root)
    }
}