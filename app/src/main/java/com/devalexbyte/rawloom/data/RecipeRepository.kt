package com.devalexbyte.rawloom.data

import android.content.Context
import android.net.Uri
import com.devalexbyte.rawloom.model.EditRecipe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

class RecipeRepository(context: Context) {

    private val recipeDir = File(context.filesDir, "recipes").apply { mkdirs() }

    @Volatile
    var copiedRecipe: EditRecipe? = null
        private set

    suspend fun save(uri: Uri, recipe: EditRecipe) = withContext(Dispatchers.IO) {
        val file = recipeFile(uri)
        file.writeText(recipe.toJson(), Charsets.UTF_8)
    }

    suspend fun load(uri: Uri): EditRecipe? = withContext(Dispatchers.IO) {
        val file = recipeFile(uri)
        if (!file.exists()) return@withContext null
        try {
            EditRecipe.fromJson(file.readText(Charsets.UTF_8))
        } catch (_: Throwable) {
            null
        }
    }

    fun copyToClipboard(recipe: EditRecipe) {
        copiedRecipe = recipe
    }

    private fun recipeFile(uri: Uri): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(uri.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return File(recipeDir, "$digest.rawloom.json")
    }
}
