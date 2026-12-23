package com.example.rawfilm.recipes

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

enum class RecipeResetOutcome {
    REVERTED_UNSAVED,
    RESET_TO_FACTORY,
    NO_CHANGE,
}

data class RecipeRegistryState(
    val recipes: List<FilmRecipe>,
    val activeFactoryDefault: FilmRecipe,
    val activeSaved: FilmRecipe,
    val currentRecipe: FilmRecipe,
    val stageFlags: PipelineStageFlags = PipelineStageFlags(),
) {
    val hasUnsavedChanges: Boolean
        get() = currentRecipe != activeSaved

    val hasSavedOverride: Boolean
        get() = activeSaved != activeFactoryDefault

    val isModified: Boolean
        get() = hasUnsavedChanges || hasSavedOverride

    val canReset: Boolean
        get() = currentRecipe != activeFactoryDefault
}

class RecipeRepository(
    recipes: List<FilmRecipe>,
    savedOverrides: Map<String, FilmRecipe> = emptyMap(),
    initialActiveId: String? = null,
    private val storageDir: File? = null,
    private val onActiveRecipeChanged: ((String) -> Unit)? = null,
) {
    private val factoryList = if (recipes.isNotEmpty()) {
        recipes
    } else {
        listOf(FilmRecipe.FALLBACK_CLASSIC_CHROME_WARM)
    }

    private val orderedIds = factoryList.map { it.id }
    private val factoryDefaultsById: Map<String, FilmRecipe> = factoryList.associateBy { it.id }
    private val savedById: MutableMap<String, FilmRecipe> = factoryList.associate { factory ->
        factory.id to (savedOverrides[factory.id]?.copy(
            id = factory.id,
            description = factory.description,
        ) ?: factory)
    }.toMutableMap()

    private val initialId = initialActiveId?.takeIf { it in factoryDefaultsById } ?: orderedIds.first()
    private val initialFactory = factoryDefaultsById.getValue(initialId)
    private val initialSaved = savedById.getValue(initialId)

    private val _state = MutableStateFlow(
        RecipeRegistryState(
            recipes = currentSavedList(),
            activeFactoryDefault = initialFactory,
            activeSaved = initialSaved,
            currentRecipe = initialSaved,
        ),
    )
    val state: StateFlow<RecipeRegistryState> = _state.asStateFlow()

    fun selectRecipe(id: String) {
        val factory = factoryDefaultsById[id] ?: return
        val saved = savedById[id] ?: factory
        _state.update { current ->
            current.copy(
                activeFactoryDefault = factory,
                activeSaved = saved,
                currentRecipe = saved,
            )
        }
        onActiveRecipeChanged?.invoke(id)
    }

    fun stepRecipe(delta: Int): FilmRecipe {
        if (orderedIds.isEmpty()) return _state.value.currentRecipe
        val currentIdx = orderedIds.indexOf(_state.value.currentRecipe.id).coerceAtLeast(0)
        val nextIdx = (currentIdx + delta).mod(orderedIds.size)
        val nextId = orderedIds[nextIdx]
        selectRecipe(nextId)
        return _state.value.currentRecipe
    }

    fun updateCurrentRecipe(transform: (FilmRecipe) -> FilmRecipe) {
        _state.update { current ->
            current.copy(currentRecipe = transform(current.currentRecipe))
        }
    }

    fun saveCurrentRecipe(): Boolean {
        val snapshot = _state.value.currentRecipe
        val dir = storageDir
        if (dir != null) {
            try {
                if (!dir.exists() && !dir.mkdirs()) {
                    Log.e(TAG, "Failed to create saved recipes directory: ${dir.absolutePath}")
                    return false
                }
                val targetFile = File(dir, "${snapshot.id}.json")
                targetFile.writeText(FilmRecipeJson.encode(snapshot))
                safeLogI("Saved recipe '${snapshot.name}' (${snapshot.id}) to ${targetFile.absolutePath}")
            } catch (e: Exception) {
                safeLogE("Failed to save recipe '${snapshot.name}' (${snapshot.id})", e)
                return false
            }
        }
        savedById[snapshot.id] = snapshot
        val updatedList = currentSavedList()
        _state.update { current ->
            if (current.currentRecipe.id == snapshot.id) {
                current.copy(
                    recipes = updatedList,
                    activeSaved = snapshot,
                )
            } else {
                current.copy(recipes = updatedList)
            }
        }
        onActiveRecipeChanged?.invoke(snapshot.id)
        return true
    }

    fun resetToDefault(): RecipeResetOutcome {
        val current = _state.value
        return when {
            current.currentRecipe != current.activeSaved -> {
                _state.update { it.copy(currentRecipe = it.activeSaved) }
                RecipeResetOutcome.REVERTED_UNSAVED
            }
            current.activeSaved != current.activeFactoryDefault -> {
                val factory = current.activeFactoryDefault
                storageDir?.let { dir ->
                    val file = File(dir, "${factory.id}.json")
                    if (file.exists() && !file.delete()) {
                        safeLogW("Failed to delete saved override file: ${file.absolutePath}")
                    }
                }
                savedById[factory.id] = factory
                val updatedList = currentSavedList()
                _state.update {
                    it.copy(
                        recipes = updatedList,
                        activeSaved = factory,
                        currentRecipe = factory,
                    )
                }
                safeLogI("Reset recipe '${factory.name}' (${factory.id}) to factory default")
                RecipeResetOutcome.RESET_TO_FACTORY
            }
            else -> RecipeResetOutcome.NO_CHANGE
        }
    }

    fun toggleStage(transform: (PipelineStageFlags) -> PipelineStageFlags) {
        _state.update { current ->
            current.copy(stageFlags = transform(current.stageFlags))
        }
    }

    fun exportCurrentRecipeJson(): String = FilmRecipeJson.encode(_state.value.currentRecipe)

    private fun currentSavedList(): List<FilmRecipe> = orderedIds.map { id ->
        savedById[id] ?: factoryDefaultsById.getValue(id)
    }

    companion object {
        private const val TAG = "RawFilmRecipes"
        private const val RECIPES_ASSET_DIR = "recipes"
        private const val SAVED_RECIPES_DIR = "saved_recipes"
        const val PREFS_NAME = "rawfilm_prefs"
        const val PREF_ACTIVE_RECIPE_ID = "active_recipe_id"
        const val PREF_NOISE_REDUCTION_LEVEL = "noise_reduction_level"

        private val FEATURED_ORDER = listOf(
            "reggies_portra",
            "kodachrome_64",
            "classic_cuban_negative",
            "kodak_portra_400_v2",
            "pacific_blues",
            "classic_chrome_warm",
        )

        fun sortRecipes(recipes: List<FilmRecipe>): List<FilmRecipe> = recipes.sortedWith(
            compareBy<FilmRecipe> { recipe ->
                val idx = FEATURED_ORDER.indexOf(recipe.id)
                if (idx >= 0) idx else Int.MAX_VALUE
            }.thenBy { it.name.lowercase() },
        )

        private fun safeLogI(message: String) {
            try {
                Log.i(TAG, message)
            } catch (_: RuntimeException) {
            }
        }

        private fun safeLogW(message: String) {
            try {
                Log.w(TAG, message)
            } catch (_: RuntimeException) {
            }
        }

        private fun safeLogE(message: String, error: Throwable) {
            try {
                Log.e(TAG, message, error)
            } catch (_: RuntimeException) {
            }
        }

        private fun loadFactoryRecipes(assets: AssetManager): List<FilmRecipe> {
            val loaded = mutableListOf<FilmRecipe>()
            try {
                val files = assets.list(RECIPES_ASSET_DIR).orEmpty()
                    .filter { it.endsWith(".json", ignoreCase = true) }
                for (fileName in files) {
                    val path = "$RECIPES_ASSET_DIR/$fileName"
                    try {
                        val text = assets.open(path).bufferedReader().use { it.readText() }
                        val recipe = FilmRecipeJson.decode(text)
                        loaded.add(recipe)
                        safeLogI("Loaded recipe '${recipe.name}' (${recipe.id}) from $path")
                    } catch (e: Exception) {
                        safeLogE("Failed to parse recipe asset $path", e)
                    }
                }
            } catch (e: Exception) {
                safeLogE("Failed to list recipe assets in $RECIPES_ASSET_DIR", e)
            }

            val sorted = sortRecipes(loaded)
            if (sorted.isEmpty()) {
                safeLogW("No valid recipes loaded from assets; using fallback classic_chrome_warm")
            }
            return sorted
        }

        private fun loadSavedOverrides(
            storageDir: File,
            validIds: Set<String>,
        ): Map<String, FilmRecipe> {
            if (!storageDir.isDirectory) return emptyMap()
            val overrides = mutableMapOf<String, FilmRecipe>()
            val files = storageDir.listFiles { f -> f.isFile && f.extension.equals("json", ignoreCase = true) }.orEmpty()
            for (file in files) {
                try {
                    val recipe = FilmRecipeJson.decode(file.readText())
                    if (recipe.id in validIds) {
                        overrides[recipe.id] = recipe
                        safeLogI("Loaded saved override '${recipe.name}' (${recipe.id}) from ${file.name}")
                    }
                } catch (e: Exception) {
                    safeLogE("Failed to parse saved recipe override ${file.name}", e)
                }
            }
            return overrides
        }

        fun fromAssets(assets: AssetManager): RecipeRepository =
            RecipeRepository(loadFactoryRecipes(assets))

        fun fromContext(context: Context): RecipeRepository {
            val appContext = context.applicationContext
            val factory = loadFactoryRecipes(appContext.assets)
            val storageDir = File(appContext.filesDir, SAVED_RECIPES_DIR)
            val overrides = loadSavedOverrides(storageDir, factory.map { it.id }.toSet())
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedActiveId = prefs.getString(PREF_ACTIVE_RECIPE_ID, null)
            val repo = RecipeRepository(
                recipes = factory,
                savedOverrides = overrides,
                initialActiveId = savedActiveId,
                storageDir = storageDir,
                onActiveRecipeChanged = { id ->
                    prefs.edit().putString(PREF_ACTIVE_RECIPE_ID, id).commit()
                },
            )
            if (savedActiveId != null) {
                val restored = repo.state.value.currentRecipe
                safeLogI("Restored active recipe '${restored.name}' (${restored.id})")
            }
            return repo
        }
    }
}
