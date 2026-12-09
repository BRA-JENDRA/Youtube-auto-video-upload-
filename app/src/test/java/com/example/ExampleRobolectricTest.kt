package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.VideoAspectRatio
import com.example.data.model.VideoLanguage
import com.example.data.model.VideoLengthPreset
import com.example.data.model.VideoProject
import com.example.data.model.VideoScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("AutoTube Studio", appName)
  }

  @Test
  fun `project map enforces rules parity for short and long videos`() {
    val scenes = (1..12).map { i ->
      VideoScene(
        sceneId = "scene_$i",
        narration = "Chapter $i narration",
        caption = "Chapter $i",
        visualPrompt = "Visual $i",
        durationSec = 25L
      )
    }
    val project = VideoProject(
      id = "proj_test123",
      userId = "user_1",
      topic = "AI Automation",
      language = VideoLanguage.HINGLISH.code,
      aspectRatio = VideoAspectRatio.VIDEO_16_9.value,
      viralTitle = "",
      scenes = scenes
    )
    val createMap = project.toCreateMap("user_1")
    assertFalse(createMap.containsKey("id"))
    assertEquals("AI Automation", createMap["viralTitle"])
    assertEquals(12L, createMap["sceneCount"])
    assertEquals(300L, createMap["totalDurationSec"])
    assertTrue(VideoLengthPreset.LONG_5M.isLongForm)
    assertFalse(VideoLengthPreset.SHORT_30S.isLongForm)
  }
}
