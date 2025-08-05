package com.example.simplecameraapp

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.media.MediaActionSound
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.KeyEvent
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    // UI组件和相机相关变量
    private lateinit var viewFinder: PreviewView
    private lateinit var cameraCaptureButton: ImageButton
    private var imageCapture: ImageCapture? = null
    private lateinit var cameraExecutor: ExecutorService
    // *** 新增：声明一个媒体声音播放器 ***
    private lateinit var mediaActionSound: MediaActionSound

    companion object {
        private const val TAG = "SimpleCameraApp"
        private const val FILENAME_FORMAT = "yyyy-MM-dd-HH-mm-ss-SSS"
        private const val REQUEST_CODE_PERMISSIONS = 10
        private val REQUIRED_PERMISSIONS = mutableListOf(Manifest.permission.CAMERA).toTypedArray()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        viewFinder = findViewById(R.id.viewFinder)
        cameraCaptureButton = findViewById(R.id.camera_capture_button)

        // 检查相机权限
        if (allPermissionsGranted()) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, REQUEST_CODE_PERMISSIONS)
        }

        // 设置拍照按钮的点击事件
        cameraCaptureButton.setOnClickListener { takePhoto() }

        // 创建一个后台线程来执行相机操作
        cameraExecutor = Executors.newSingleThreadExecutor()

        // *** 新增：初始化媒体声音播放器并加载快门音效 ***
        mediaActionSound = MediaActionSound()
        mediaActionSound.load(MediaActionSound.SHUTTER_CLICK)
    }

    /**
     * 检查所有需要的权限是否都已授予
     */
    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * 初始化并启动相机
     */
    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            // 用于将相机的生命周期绑定到Activity的生命周期
            val cameraProvider: ProcessCameraProvider = cameraProviderFuture.get()

            // 设置预览
            val preview = Preview.Builder()
                .build()
                .also {
                    it.setSurfaceProvider(viewFinder.surfaceProvider)
                }

            // 设置拍照用例
            imageCapture = ImageCapture.Builder().build()

            // 选择后置摄像头作为默认
            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

            try {
                // 在重新绑定之前取消绑定所有用例
                cameraProvider.unbindAll()

                // 将用例绑定到相机
                cameraProvider.bindToLifecycle(
                    this, cameraSelector, preview, imageCapture
                )

            } catch (exc: Exception) {
                Log.e(TAG, "Use case binding failed", exc)
            }

        }, ContextCompat.getMainExecutor(this))
    }

    /**
     * 执行拍照操作
     */
    private fun takePhoto() {
        // 获取一个稳定的ImageCapture用例引用
        val imageCapture = imageCapture ?: return

        // *** 新增：在拍照前播放快门声 ***
        mediaActionSound.play(MediaActionSound.SHUTTER_CLICK)

        // 创建带时间戳的文件名和MediaStore条目
        val name = SimpleDateFormat(FILENAME_FORMAT, Locale.CHINA).format(System.currentTimeMillis())
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SimpleCameraApp")
            }
        }

        // 创建用于保存图片的输出选项
        val outputOptions = ImageCapture.OutputFileOptions.Builder(
            contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            contentValues
        ).build()

        // 设置图像捕捉监听器，在照片拍摄后触发
        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onError(exc: ImageCaptureException) {
                    val msg = getString(R.string.photo_capture_failed, exc.message)
                    Toast.makeText(baseContext, msg, Toast.LENGTH_SHORT).show()
                    Log.e(TAG, "Photo capture failed: ${exc.message}", exc)
                }

                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    val msg = getString(R.string.photo_saved_successfully)
                    Toast.makeText(baseContext, msg, Toast.LENGTH_SHORT).show()
                    Log.d(TAG, "Photo capture succeeded: ${output.savedUri}")
                }
            }
        )
    }

    // 终极解决方案：监听所有可能的蓝牙快门按键
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 将所有可能的快门键都加入监听列表，大大提高兼容性
        return when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_CAMERA,
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                // 只在按键“按下”的瞬间触发拍照，防止重复触发
                if (event.action == KeyEvent.ACTION_DOWN) {
                    Log.d(TAG, "Shutter key pressed: ${event.keyCode}")
                    takePhoto()
                }
                // 返回true，告诉系统这个事件我们已经完全处理了，不要再做其他事（比如调节音量）
                true
            }
            else -> {
                // 对于其他无关按键，我们不干预，交还给系统处理
                super.dispatchKeyEvent(event)
            }
        }
    }


    /**
     * 处理权限请求的结果
     */
    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            if (allPermissionsGranted()) {
                startCamera()
            } else {
                Toast.makeText(this, getString(R.string.permission_request), Toast.LENGTH_SHORT).show()
                finish() // 如果用户拒绝权限，则关闭应用
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        // *** 新增：在Activity销毁时释放声音播放器资源 ***
        mediaActionSound.release()
    }
}