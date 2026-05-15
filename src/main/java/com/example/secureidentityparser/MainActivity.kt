package com.example.secureidentityparser

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricPrompt
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors

// CRITICAL CHANGE: We use FragmentActivity to support the Biometric Prompt
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CameraScreen(this)
        }
    }
}

@Composable
fun CameraScreen(activity: FragmentActivity) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }

    // THE VAULT STATE
    // Holds the encrypted Pair(IV, Ciphertext)
    var encryptedVault by remember { mutableStateOf<Pair<ByteArray, ByteArray>?>(null) }
    var isUnlocked by remember { mutableStateOf(false) }
    var decryptedDisplay by remember { mutableStateOf("") }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted -> hasCameraPermission = isGranted }
    )

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    if (hasCameraPermission) {
        Box(modifier = Modifier.fillMaxSize()) {

            CameraPreviewFeed(
                onDataExtracted = { rawData ->
                    // The moment we read data, encrypt it instantly and store it in the vault
                    if (encryptedVault == null) {
                        encryptedVault = SecurityVault.encrypt(rawData)
                        isUnlocked = false
                    }
                }
            )

            IdAlignmentMask()

            // THE SECURE UI OVERLAY
            if (encryptedVault != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 40.dp, start = 16.dp, end = 16.dp)
                        .fillMaxWidth()
                        .background(
                            color = if (isUnlocked) Color(0xFF00C853) else Color(0xFFD32F2F), // Green if unlocked, Red if locked
                            shape = RoundedCornerShape(12.dp)
                        )
                        // Tapping the card triggers the fingerprint scanner
                        .clickable {
                            if (!isUnlocked) {
                                authenticateAndDecrypt(activity, encryptedVault!!) { decryptedText ->
                                    decryptedDisplay = decryptedText
                                    isUnlocked = true
                                }
                            } else {
                                // Tap again to relock and scan a new ID
                                encryptedVault = null
                                isUnlocked = false
                            }
                        }
                        .padding(16.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = if (isUnlocked) "Vault Unlocked (Tap to reset)" else "Vault Locked (Tap to Authenticate)",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            // Show raw data ONLY if unlocked. Otherwise, show masks.
                            text = if (isUnlocked) decryptedDisplay else "XXXX-XXXX-****\nDOB: **/**/****",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        )
                    }
                }
            }
        }
    } else {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text = "Camera permission is required.")
        }
    }
}

// THE FINGERPRINT TRIGGER
fun authenticateAndDecrypt(
    activity: FragmentActivity,
    vaultData: Pair<ByteArray, ByteArray>,
    onSuccess: (String) -> Unit
) {
    val executor = ContextCompat.getMainExecutor(activity)
    val biometricPrompt = BiometricPrompt(activity, executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                // If fingerprint matches, decrypt the data!
                val (iv, cipherText) = vaultData
                val decrypted = SecurityVault.decrypt(iv, cipherText)
                onSuccess(decrypted)
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                Toast.makeText(activity, "Authentication failed.", Toast.LENGTH_SHORT).show()
            }
        })

    val promptInfo = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Unlock Data Vault")
        .setSubtitle("Confirm biometric to decrypt ID data")
        .setNegativeButtonText("Cancel")
        .build()

    biometricPrompt.authenticate(promptInfo)
}

// ... THE CAMERA AND ML PIPELINE (Unchanged)
@Composable
fun CameraPreviewFeed(onDataExtracted: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    AndroidView(
        factory = { ctx ->
            val previewView = PreviewView(ctx)
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            val cameraExecutor = Executors.newSingleThreadExecutor()

            cameraProviderFuture.addListener({
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                val imageAnalyzer = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also {
                        it.setAnalyzer(cameraExecutor, IdTextAnalyzer { extractedText ->
                            onDataExtracted(extractedText)
                        })
                    }

                val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

                try {
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageAnalyzer)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }, ContextCompat.getMainExecutor(ctx))

            previewView
        },
        modifier = Modifier.fillMaxSize()
    )
}

@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
class IdTextAnalyzer(private val onValidDataFound: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val aadhaarRegex = Regex("\\b\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}\\b")
    private val dobRegex = Regex("\\b\\d{2}/\\d{2}/\\d{4}\\b")

    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage != null) {
            val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)

            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val aadhaarMatch = aadhaarRegex.find(visionText.text)?.value
                    val dobMatch = dobRegex.find(visionText.text)?.value

                    if (aadhaarMatch != null) {
                        val dobString = if (dobMatch != null) "\nDOB: $dobMatch" else ""
                        onValidDataFound("ID: $aadhaarMatch$dobString")
                    }
                }
                .addOnCompleteListener {
                    imageProxy.close()
                }
        } else {
            imageProxy.close()
        }
    }
}

@Composable
fun IdAlignmentMask() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 0.99f }
        ) {
            drawRect(color = Color.Black.copy(alpha = 0.7f))

            val cutoutWidth = size.width * 0.85f
            val cutoutHeight = cutoutWidth * 0.63f
            val topLeftOffset = Offset((size.width - cutoutWidth) / 2, (size.height - cutoutHeight) / 2)

            drawRoundRect(
                color = Color.Transparent,
                topLeft = topLeftOffset,
                size = Size(cutoutWidth, cutoutHeight),
                cornerRadius = CornerRadius(40f, 40f),
                blendMode = BlendMode.Clear
            )

            drawRoundRect(
                color = Color.White,
                topLeft = topLeftOffset,
                size = Size(cutoutWidth, cutoutHeight),
                cornerRadius = CornerRadius(40f, 40f),
                style = Stroke(width = 8f)
            )
        }

        Text(
            text = "Align ID Card Here",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 120.dp)
        )
    }
}