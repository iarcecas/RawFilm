package com.example.rawfilm.recipes

import com.example.rawfilm.storage.ShotSidecarMetadata
import com.example.rawfilm.ui.components.EDITOR_ORIGINAL_ID
import com.example.rawfilm.ui.components.computeRecipeOrbPalette
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FilmRecipeTest {

    private val starterJson = """
        {
          "id": "classic_chrome_warm",
          "name": "Classic Chrome Warm",
          "description": "Muted contrast, warm daylight shift, soft highlights, subtle fine grain.",
          "exposureBiasEv": -0.3,
          "wbTempShift": 2,
          "wbTintShift": -4,
          "dynamicRange": 200,
          "highlightTone": -1.0,
          "shadowTone": 1.0,
          "saturation": -0.15,
          "chromaRolloff": 0.35,
          "grainStrength": 0.22,
          "grainSize": 0.35,
          "vignette": 0.12
        }
    """.trimIndent()

    @Test
    fun decode_legacyJsonKeepsNewFieldsAtBackwardsCompatibleDefaults() {
        val recipe = FilmRecipeJson.decode(starterJson)
        assertEquals("classic_chrome_warm", recipe.id)
        assertEquals("Classic Chrome Warm", recipe.name)
        assertEquals(FilmRecipe.COLOR_PROFILE_CLASSIC_CHROME, recipe.colorProfile)
        assertEquals(0, recipe.colorProfileIndex())
        assertEquals(0, recipe.wbKelvin)
        assertEquals(0f, recipe.greenTint, 0.0001f)
        assertEquals(0f, recipe.clarity, 0.0001f)
        assertEquals(0f, recipe.sharpness, 0.0001f)
        assertEquals(-0.3f, recipe.exposureBiasEv, 0.0001f)
        assertEquals(2, recipe.wbTempShift)
        assertEquals(-4, recipe.wbTintShift)
        assertEquals(200, recipe.dynamicRange)
        assertEquals(-1.0f, recipe.highlightTone, 0.0001f)
        assertEquals(1.0f, recipe.shadowTone, 0.0001f)
        assertEquals(-0.15f, recipe.saturation, 0.0001f)
        assertEquals(0.35f, recipe.chromaRolloff, 0.0001f)
        assertEquals(0.22f, recipe.grainStrength, 0.0001f)
        assertEquals(0.35f, recipe.grainSize, 0.0001f)
        assertEquals(0.12f, recipe.vignette, 0.0001f)
    }

    @Test
    fun encodeAndDecode_roundTripsIdenticallyIncludingExtendedFields() {
        val original = FilmRecipe(
            id = "custom_extended",
            name = "Custom Extended",
            description = "Extended fields preserved.",
            colorProfile = FilmRecipe.COLOR_PROFILE_CLASSIC_NEGATIVE,
            wbKelvin = 5500,
            exposureBiasEv = 0.2f,
            wbTempShift = 3,
            wbTintShift = -4,
            greenTint = 0.08f,
            dynamicRange = 400,
            highlightTone = -1.5f,
            shadowTone = 2.0f,
            saturation = 0.25f,
            chromaRolloff = 0.55f,
            clarity = -3.0f,
            sharpness = -1.5f,
            grainStrength = 0.45f,
            grainSize = 0.75f,
            vignette = 0.18f,
        )
        val encoded = FilmRecipeJson.encode(original)
        assertTrue(encoded.contains("\"colorProfile\""))
        assertTrue(encoded.contains("\"wbKelvin\""))
        assertTrue(encoded.contains("\"greenTint\""))
        assertTrue(encoded.contains("\"clarity\""))
        assertTrue(encoded.contains("\"sharpness\""))
        val decoded = FilmRecipeJson.decode(encoded)
        assertEquals(original, decoded)
        assertEquals(1, decoded.colorProfileIndex())
    }

    @Test
    fun bundledRecipeAssets_parseCleanlyAndSortInExpectedOrder() {
        val assetsDir = listOf(
            File("src/main/assets/recipes"),
            File("app/src/main/assets/recipes"),
        ).firstOrNull { it.isDirectory }
        assertTrue("recipes assets directory not found", assetsDir != null)

        val recipes = assetsDir!!.listFiles { f -> f.extension.equals("json", ignoreCase = true) }
            .orEmpty()
            .map { FilmRecipeJson.decode(it.readText()) }
        val sorted = RecipeRepository.sortRecipes(recipes)

        assertTrue(
            "Expected short vibe descriptions (<= 32 chars) on all bundled recipes",
            sorted.all { it.description.isNotBlank() && it.description.length <= 32 },
        )

        assertEquals(
            listOf(
                "reggies_portra",
                "kodachrome_64",
                "classic_cuban_negative",
                "kodak_portra_400_v2",
                "pacific_blues",
                "classic_chrome_warm",
            ),
            sorted.map { it.id },
        )

        val byId = sorted.associateBy { it.id }

        assertTrue(
            "Expected all bundled recipes to default grainStrength=0.0 and vignette=0.0",
            sorted.all { it.grainStrength == 0f && it.vignette == 0f },
        )

        val reggie = byId.getValue("reggies_portra")
        assertEquals("Reggie's Portra", reggie.name)
        assertEquals("classic_chrome", reggie.colorProfile)
        assertEquals(0, reggie.wbKelvin)
        assertEquals(-2.0f, reggie.sharpness, 0.0001f)

        val kodachrome = byId.getValue("kodachrome_64")
        assertEquals("Kodachrome 64", kodachrome.name)
        assertEquals(5500, kodachrome.wbKelvin)
        assertEquals(2.0f, kodachrome.clarity, 0.0001f)
        assertEquals(1.0f, kodachrome.sharpness, 0.0001f)

        val cuban = byId.getValue("classic_cuban_negative")
        assertEquals("Classic Cuban Negative", cuban.name)
        assertEquals("classic_negative", cuban.colorProfile)
        assertEquals(400, cuban.dynamicRange)
        assertEquals(-4.0f, cuban.clarity, 0.0001f)
        assertEquals(0.80f, cuban.grainSize, 0.0001f)

        val portraV2 = byId.getValue("kodak_portra_400_v2")
        assertEquals("Kodak Portra 400 v2", portraV2.name)
        assertEquals(5200, portraV2.wbKelvin)
        assertEquals(0.09f, portraV2.greenTint, 0.0001f)
        assertEquals(-2.0f, portraV2.shadowTone, 0.0001f)
        assertEquals(0f, portraV2.grainStrength, 0.0001f)
        assertEquals(0f, portraV2.vignette, 0.0001f)

        val pacific = byId.getValue("pacific_blues")
        assertEquals("Pacific Blues", pacific.name)
        assertEquals("classic_negative", pacific.colorProfile)
        assertEquals(5800, pacific.wbKelvin)
        assertEquals(3.0f, pacific.shadowTone, 0.0001f)
        assertEquals(-3.0f, pacific.clarity, 0.0001f)
        assertEquals(0.40f, pacific.saturation, 0.0001f)
    }

    @Test
    fun repository_tracksModificationsResetAndStageToggles() {
        val base = FilmRecipeJson.decode(starterJson)
        val repo = RecipeRepository(listOf(base))
        assertFalse(repo.state.value.isModified)

        repo.updateCurrentRecipe { it.copy(wbTempShift = 5, clarity = -2.0f) }
        assertTrue(repo.state.value.isModified)
        assertEquals(5, repo.state.value.currentRecipe.wbTempShift)
        assertEquals(-2.0f, repo.state.value.currentRecipe.clarity, 0.0001f)

        repo.resetToDefault()
        assertFalse(repo.state.value.isModified)
        assertEquals(base, repo.state.value.currentRecipe)

        repo.toggleStage {
            it.copy(
                noiseReduction = false,
                claritySharpness = false,
                grainAndVignette = false,
                toneCurve = false,
            )
        }
        assertFalse(repo.state.value.stageFlags.noiseReduction)
        assertFalse(repo.state.value.stageFlags.claritySharpness)
        assertFalse(repo.state.value.stageFlags.grainAndVignette)
        assertFalse(repo.state.value.stageFlags.toneCurve)
        assertTrue(repo.state.value.stageFlags.wbColorShift)
    }

    @Test
    fun repository_persistsSavedOverridesAndSupportsTwoStepReset() {
        val tempDir = Files.createTempDirectory("rawfilm_recipes_test").toFile()
        try {
            val baseA = FilmRecipeJson.decode(starterJson)
            val baseB = baseA.copy(id = "second_recipe", name = "Second Recipe")
            val repo = RecipeRepository(
                recipes = listOf(baseA, baseB),
                storageDir = tempDir,
            )

            assertFalse(repo.state.value.hasUnsavedChanges)
            assertFalse(repo.state.value.hasSavedOverride)
            assertFalse(repo.state.value.canReset)

            // Tweak A without saving yet
            repo.updateCurrentRecipe { it.copy(wbTempShift = 6, clarity = -1.5f) }
            assertTrue(repo.state.value.hasUnsavedChanges)
            assertFalse(repo.state.value.hasSavedOverride)
            assertTrue(repo.state.value.canReset)

            // Save A to disk
            assertTrue(repo.saveCurrentRecipe())
            val savedFile = File(tempDir, "${baseA.id}.json")
            assertTrue(savedFile.exists())
            assertFalse(repo.state.value.hasUnsavedChanges)
            assertTrue(repo.state.value.hasSavedOverride)
            assertTrue(repo.state.value.canReset)

            // Switching away and back preserves saved edits
            repo.selectRecipe(baseB.id)
            assertEquals(baseB, repo.state.value.currentRecipe)
            repo.selectRecipe(baseA.id)
            assertEquals(6, repo.state.value.currentRecipe.wbTempShift)
            assertEquals(-1.5f, repo.state.value.currentRecipe.clarity, 0.0001f)

            // Reload into a brand-new repository simulating app restart (and verify factory short description wins)
            val staleSaved = FilmRecipeJson.decode(savedFile.readText()).copy(
                description = "A very long obsolete legacy description that should be replaced by the short tag.",
            )
            val reloadedRepo = RecipeRepository(
                recipes = listOf(baseA.copy(description = "muted warm, soft"), baseB),
                savedOverrides = mapOf(staleSaved.id to staleSaved),
                initialActiveId = baseA.id,
                storageDir = tempDir,
            )
            assertEquals("muted warm, soft", reloadedRepo.state.value.currentRecipe.description)
            assertEquals(6, reloadedRepo.state.value.currentRecipe.wbTempShift)
            assertEquals(-1.5f, reloadedRepo.state.value.currentRecipe.clarity, 0.0001f)
            assertTrue(reloadedRepo.state.value.hasSavedOverride)
            assertFalse(reloadedRepo.state.value.hasUnsavedChanges)

            // Unsaved tweak on top of saved override -> first reset reverts unsaved tweaks only
            reloadedRepo.updateCurrentRecipe { it.copy(wbTempShift = -3) }
            assertEquals(RecipeResetOutcome.REVERTED_UNSAVED, reloadedRepo.resetToDefault())
            assertEquals(6, reloadedRepo.state.value.currentRecipe.wbTempShift)
            assertTrue(reloadedRepo.state.value.hasSavedOverride)
            assertTrue(savedFile.exists())

            // Second reset restores factory default and deletes override file
            assertEquals(RecipeResetOutcome.RESET_TO_FACTORY, reloadedRepo.resetToDefault())
            assertEquals(baseA.copy(description = "muted warm, soft"), reloadedRepo.state.value.currentRecipe)
            assertFalse(reloadedRepo.state.value.hasSavedOverride)
            assertFalse(reloadedRepo.state.value.canReset)
            assertFalse(savedFile.exists())
            assertEquals(RecipeResetOutcome.NO_CHANGE, reloadedRepo.resetToDefault())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun repository_stepRecipeWrapsAndPersistsActiveId() {
        val r1 = FilmRecipe(id = "one", name = "One")
        val r2 = FilmRecipe(id = "two", name = "Two")
        val r3 = FilmRecipe(id = "three", name = "Three")
        var lastPersisted: String? = null
        val repo = RecipeRepository(
            recipes = listOf(r1, r2, r3),
            onActiveRecipeChanged = { lastPersisted = it },
        )

        assertEquals("one", repo.state.value.currentRecipe.id)
        repo.stepRecipe(-1)
        assertEquals("three", repo.state.value.currentRecipe.id)
        assertEquals("three", lastPersisted)

        repo.stepRecipe(1)
        assertEquals("one", repo.state.value.currentRecipe.id)
        assertEquals("one", lastPersisted)

        repo.stepRecipe(1)
        assertEquals("two", repo.state.value.currentRecipe.id)
        assertEquals("two", lastPersisted)
    }

    @Test
    fun computeRecipeOrbPalette_producesDistinctValidPalettes() {
        val original = computeRecipeOrbPalette(
            FilmRecipe(id = EDITOR_ORIGINAL_ID, name = "Original", colorProfile = FilmRecipe.COLOR_PROFILE_NEUTRAL),
        )
        val reggie = computeRecipeOrbPalette(
            FilmRecipe(id = "reggies_portra", name = "Reggie's Portra", wbTempShift = 2, wbTintShift = -4),
        )
        val pacific = computeRecipeOrbPalette(
            FilmRecipe(
                id = "pacific_blues",
                name = "Pacific Blues",
                colorProfile = FilmRecipe.COLOR_PROFILE_CLASSIC_NEGATIVE,
                wbKelvin = 5800,
                saturation = 0.4f,
            ),
        )
        val cuban = computeRecipeOrbPalette(
            FilmRecipe(
                id = "classic_cuban_negative",
                name = "Classic Cuban Negative",
                colorProfile = FilmRecipe.COLOR_PROFILE_CLASSIC_NEGATIVE,
                wbTempShift = 4,
                wbTintShift = -5,
            ),
        )
        assertNotEquals(original.midtone, reggie.midtone)
        assertNotEquals(reggie.midtone, pacific.midtone)
        assertNotEquals(pacific.midtone, cuban.midtone)
        assertNotEquals(reggie.glow, pacific.glow)
    }

    @Test
    fun shotSidecarMetadata_roundTripsRecipeStrengthAndDefaultsToOne() {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val recipe = FilmRecipe(id = "reggies_portra", name = "Reggie's Portra")
        val original = ShotSidecarMetadata(
            shotId = "RAWFILM_20261222_183000_000",
            lensLabel = "1x",
            iso = 200,
            exposureTimeNs = 8_000_000L,
            recipeStrength = 0.65f,
            recipe = recipe,
        )
        val encoded = json.encodeToString(ShotSidecarMetadata.serializer(), original)
        val decoded = json.decodeFromString(ShotSidecarMetadata.serializer(), encoded)
        assertEquals(0.65f, decoded.recipeStrength, 0.0001f)

        val legacyJson = """
            {
              "shotId": "RAWFILM_LEGACY",
              "lensLabel": "1x",
              "recipe": { "id": "reggies_portra", "name": "Reggie's Portra" }
            }
        """.trimIndent()
        val legacy = json.decodeFromString(ShotSidecarMetadata.serializer(), legacyJson)
        assertEquals(1.0f, legacy.recipeStrength, 0.0001f)
    }
}
