package com.bit.activity

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.bit.models.enums.ProviderType
import com.bit.ui.screen.files.ModelPickerScreen
import com.bit.ui.theme.NeuroVerseTheme

class ModelPickerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NeuroVerseTheme {
                Surface(Modifier.fillMaxSize()) {
                    ModelPickerScreen(
                        onModelPicked = { uri, providerType, projectorUri ->
                            startActivity(
                                Intent(this, ModelLoadingActivity::class.java).apply {
                                    putExtra(EXTRA_RESULT_URI, uri.toString())
                                    putExtra(EXTRA_PICKER_MODE, providerType.name)
                                    if (projectorUri != null) {
                                        putExtra(EXTRA_PROJECTOR_URI, projectorUri.toString())
                                    }
                                    com.bit.util.SafAccess.grantUriClipData(this, uri, projectorUri)
                                    flags = (flags or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                }
                            )
                            finish()
                        },
                        onClose = { finish() }
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_RESULT_URI = "model_uri"
        const val EXTRA_RESULT_FILE_PATH = "model_file_path"  // Legacy compat
        const val EXTRA_PICKER_MODE = "picker_mode"
        const val EXTRA_PROJECTOR_URI = "projector_uri"
    }
}
