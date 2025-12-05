package com.example.recipe
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.recipe.ui.theme.RECIPETheme
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBar
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RECIPETheme {
                RecipeApp(
                    showToast = { msg ->
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeApp(showToast: (String) -> Unit) {

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Leftover Recipe Finder") }
            )
        }
    ) { paddingValues ->
        RecipeScreen(

            modifier = Modifier.padding(paddingValues),
            showToast = showToast,
            showSnackbar = { msg ->
                scope.launch {
                    snackbarHostState.showSnackbar(msg)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun RecipeScreen(
    modifier: Modifier = Modifier,
    showToast: (String) -> Unit,
    showSnackbar: (String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var recipes by remember { mutableStateOf<List<Recipe>>(emptyList()) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val imagePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let {
                try {
                    val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val src = ImageDecoder.createSource(context.contentResolver, uri)
                        ImageDecoder.decodeBitmap(src)
                    } else {
                        @Suppress("DEPRECATION")
                        MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                    }
                    selectedBitmap = bmp
                    showSnackbar("Image selected ✅")
                } catch (e: Exception) {
                    showToast("Failed to load image")
                }
            }
        }

    val carouselState = rememberLazyListState()

    // ✅ FULL SCREEN SCROLL
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {

        // ---------- HEADER / HERO ----------
        Text(
            text = "🍳 Leftover Recipe Finder",
            style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.Bold
            )
        )

        Spacer(Modifier.height(6.dp))

        Text(
            text = "Upload a leftover photo and let AI create recipes for you.",
            style = MaterialTheme.typography.bodyMedium
        )

        Spacer(Modifier.height(12.dp))

        // ---------- BUTTONS ----------
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {

            Button(
                onClick = { imagePicker.launch("image/*") },
                enabled = !isLoading
            ) {
                Text("Select Image")
            }

            OutlinedButton(
                enabled = selectedBitmap != null && !isLoading,
                onClick = {
                    coroutineScope.launch {
                        isLoading = true
                        errorText = null
                        try {
                            val base64 = bitmapToBase64(selectedBitmap!!)
                            recipes = GeminiClient.getRecipesFromImage(base64)
                        } catch (e: Exception) {
                            errorText = "Failed to generate recipes"
                        }
                        isLoading = false
                    }
                }
            ) {
                Text("Generate Recipes")
            }
        }

        // ---------- LOADER ----------
        if (isLoading) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                Text("Generating recipes...")
            }
        }

        // ---------- IMAGE PREVIEW ----------
        selectedBitmap?.let {
            Spacer(Modifier.height(16.dp))
            Text("Selected Image", fontWeight = FontWeight.SemiBold)

            Spacer(Modifier.height(6.dp))

            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .clip(RoundedCornerShape(16.dp))
            )
        }

        // ---------- ERROR ----------
        errorText?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = MaterialTheme.colorScheme.error)
        }

        // ---------- TITLE ----------
        Spacer(Modifier.height(16.dp))

        Text(
            text = "🍽 AI Recipe Suggestions",
            style = MaterialTheme.typography.titleMedium
        )

        Spacer(Modifier.height(10.dp))

        // ---------- CAROUSEL ----------
        if (recipes.isNotEmpty()) {

            LazyRow(
                modifier = Modifier.height(520.dp),
                state = carouselState,
                flingBehavior = rememberSnapFlingBehavior(carouselState),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 16.dp)
            ) {
                items(recipes) { recipe ->
                    RecipeCard(
                        recipe = recipe,
                        modifier = Modifier.width(320.dp)
                    )
                }
            }
        } else {

            Spacer(Modifier.height(40.dp))

            Text(
                text = "No recipes yet. Upload an image to generate suggestions!",
                color = Color.Gray,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}


@Composable
fun RecipeCard(
    recipe: Recipe,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(6.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {

            Text(
                recipe.title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                softWrap = true,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                recipe.description,
                softWrap = true
            )

            Spacer(Modifier.height(4.dp))

            Text("Ingredients", fontWeight = FontWeight.SemiBold)

            recipe.ingredients.forEach {
                Text("• $it", softWrap = true)
            }

            Spacer(Modifier.height(4.dp))

            Text("Steps", fontWeight = FontWeight.SemiBold)

            recipe.steps.forEachIndexed { index, step ->
                Text(
                    "${index + 1}. $step",
                    softWrap = true
                )
            }

            recipe.tips?.let {
                Spacer(Modifier.height(4.dp))
                Text("Tips", fontWeight = FontWeight.SemiBold)
                Text(it, softWrap = true)
            }
        }
    }
}


// ---------- helpers ----------

fun loadBitmapFromUriSafely(
    contentResolver: android.content.ContentResolver,
    uri: Uri
): Bitmap? {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(contentResolver, uri)
            ImageDecoder.decodeBitmap(source)
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.getBitmap(contentResolver, uri)
        }
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}

fun bitmapToBase64(bitmap: Bitmap): String {
    val stream = ByteArrayOutputStream()

    // Reduce resolution
    val scaledBitmap = Bitmap.createScaledBitmap(
        bitmap,
        512,
        (bitmap.height * (512f / bitmap.width)).toInt(),
        true
    )

    scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 60, stream)

    return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
}

