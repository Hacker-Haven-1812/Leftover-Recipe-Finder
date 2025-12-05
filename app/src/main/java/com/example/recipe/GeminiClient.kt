package com.example.recipe

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

// ---------- DATA MODEL ----------
data class Recipe(
    val title: String,
    val description: String,
    val ingredients: List<String>,
    val steps: List<String>,
    val tips: String?
)

// ---------- GEMINI CLIENT ----------
object GeminiClient {

    // Gemini endpoint
    private const val BASE_URL =
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent"

    private val client = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .build()

    /**
     * Send base64 image to Gemini Vision and get list of recipes.
     */
    suspend fun getRecipesFromImage(base64Image: String): List<Recipe> =
        withContext(Dispatchers.IO) {
            try {
                val prompt = """
                    You are an AI chef specializing in making recipes from leftover food.
                    Look at the image and infer the main ingredients and type of dish.
                    Then create 2–3 creative recipes the user can cook now.

                    IMPORTANT:
                    Return ONLY valid JSON (no markdown, no extra text) in exactly this format:

                    {
                      "recipes": [
                        {
                          "title": "string",
                          "description": "string",
                          "ingredients": ["string", "..."],
                          "steps": ["string", "..."],
                          "tips": "string"
                        }
                      ]
                    }
                """.trimIndent()

                // Build Gemini request JSON
                val bodyJson = JSONObject().apply {
                    put(
                        "contents", JSONArray().put(
                            JSONObject().apply {
                                put(
                                    "parts", JSONArray().apply {
                                        // Prompt text
                                        put(JSONObject().put("text", prompt))
                                        // Image as inline_data (correct name)
                                        put(
                                            JSONObject().put(
                                                "inline_data",
                                                JSONObject()
                                                    .put("mime_type", "image/jpeg")
                                                    .put("data", base64Image)
                                            )
                                        )
                                    }
                                )
                            }
                        )
                    )
                }

                val requestBody = bodyJson.toString()
                    .toRequestBody("application/json".toMediaType())

                // You can inline the key OR use BuildConfig.GEMINI_API_KEY
                val request = Request.Builder()
                    .url("$BASE_URL?key=AIzaSyC2p1xP6yYmePKFs4oMLXaejL3Jd4pOGQQ")
                    // .url("$BASE_URL?key=${BuildConfig.GEMINI_API_KEY}")
                    .post(requestBody)
                    .build()

                val response = client.newCall(request).execute()
                val responseString = response.body?.string().orEmpty()

                Log.d("GeminiClient", "Gemini response: $responseString")

                parseRecipes(responseString)
            } catch (e: Exception) {
                Log.e("GeminiClient", "Error calling Gemini", e)
                listOf(
                    Recipe(
                        title = "Error generating recipes",
                        description = e.message ?: "Unknown Gemini error",
                        ingredients = emptyList(),
                        steps = emptyList(),
                        tips = null
                    )
                )
            }
        }

    /**
     * Parse Gemini's JSON response into a list of Recipe objects.
     */
    private fun parseRecipes(json: String): List<Recipe> {
        return try {
            val root = JSONObject(json)

            // 1) Handle Gemini API errors
            if (root.has("error")) {
                val err = root.getJSONObject("error")
                return listOf(
                    Recipe(
                        title = "Gemini API Error",
                        description = err.optString("message", "Unknown Gemini error"),
                        ingredients = emptyList(),
                        steps = emptyList(),
                        tips = null
                    )
                )
            }

            // 2) Get candidates -> content -> parts[0].text
            val candidates = root.optJSONArray("candidates")
                ?: return listOf(
                    Recipe(
                        title = "Gemini returned no candidates",
                        description = json,
                        ingredients = emptyList(),
                        steps = emptyList(),
                        tips = null
                    )
                )

            if (candidates.length() == 0) {
                return listOf(
                    Recipe(
                        title = "Gemini returned empty candidates",
                        description = json,
                        ingredients = emptyList(),
                        steps = emptyList(),
                        tips = null
                    )
                )
            }

            val content = candidates
                .getJSONObject(0)
                .getJSONObject("content")
            val parts = content.optJSONArray("parts")
                ?: return listOf(
                    Recipe(
                        title = "Gemini returned no parts",
                        description = json,
                        ingredients = emptyList(),
                        steps = emptyList(),
                        tips = null
                    )
                )

            if (parts.length() == 0) {
                return listOf(
                    Recipe(
                        title = "Gemini returned empty parts",
                        description = json,
                        ingredients = emptyList(),
                        steps = emptyList(),
                        tips = null
                    )
                )
            }

            val rawText = parts.getJSONObject(0).optString("text")

            // 3) Clean bad Gemini formatting and extract JSON
            val extractedJson = extractJsonObject(rawText)

            // 4) Parse cleaned JSON
            val cleanRoot = JSONObject(extractedJson)
            val recipesJson = cleanRoot.optJSONArray("recipes") ?: JSONArray()

            val recipes = mutableListOf<Recipe>()

            for (i in 0 until recipesJson.length()) {
                val r = recipesJson.getJSONObject(i)

                val ingredients = mutableListOf<String>()
                val ingArr = r.optJSONArray("ingredients") ?: JSONArray()
                for (j in 0 until ingArr.length()) {
                    ingredients.add(ingArr.optString(j))
                }

                val steps = mutableListOf<String>()
                val stepArr = r.optJSONArray("steps") ?: JSONArray()
                for (j in 0 until stepArr.length()) {
                    steps.add(stepArr.optString(j))
                }

                recipes.add(
                    Recipe(
                        title = r.optString("title", "Untitled"),
                        description = r.optString("description", ""),
                        ingredients = ingredients,
                        steps = steps,
                        tips = r.optString("tips", null)
                    )
                )
            }

            if (recipes.isEmpty()) {
                listOf(
                    Recipe(
                        title = "No recipes parsed",
                        description = rawText,
                        ingredients = emptyList(),
                        steps = emptyList(),
                        tips = "Gemini response could not be structured"
                    )
                )
            } else {
                recipes
            }
        } catch (e: Exception) {
            e.printStackTrace()
            listOf(
                Recipe(
                    title = "Failed to parse Gemini response",
                    description = json,
                    ingredients = emptyList(),
                    steps = emptyList(),
                    tips = e.message
                )
            )
        }
    }

    /**
     * Extract the first {...} JSON block from a messy text string (removes ```json fences etc.)
     */
    private fun extractJsonObject(text: String): String {
        val cleaned = text
            .replace("```json", "")
            .replace("```", "")
            .trim()

        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')

        return if (start != -1 && end != -1 && end > start) {
            cleaned.substring(start, end + 1)
        } else {
            cleaned // fall back to original
        }
    }
}
