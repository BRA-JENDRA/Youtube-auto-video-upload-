package com.example.ui.navigation

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import com.example.R
import com.example.auth.attemptAutoSignIn
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.data.ai.AiDirectorService
import com.example.data.firebase.ProjectRepository
import com.example.data.youtube.YouTubeApiService
import com.example.media.TtsAudioSynthesizer
import com.example.media.VideoRenderer
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CreateStudioScreen
import com.example.ui.screens.ProjectsLibraryScreen
import com.example.ui.screens.VideoEditorScreen
import com.example.ui.screens.YouTubePublishSheet
import com.example.ui.viewmodel.StudioViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class StudioTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    STUDIO("Studio", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome),
    EDITOR("Editor", Icons.Filled.MovieCreation, Icons.Outlined.MovieCreation),
    LIBRARY("Library", Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary)
}

@Composable
fun AutoTubeApp(auth: FirebaseAuth = Firebase.auth) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    LaunchedEffect(Unit) {
        if (auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {},
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            AuthenticatedStudioShell(
                currentUserId = user.uid,
                userPhotoUrl = user.photoUrl?.toString(),
                userDisplayName = user.displayName ?: user.email ?: "Creator",
                onSignOut = {
                    signOut(credentialManager, scope)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedStudioShell(
    currentUserId: String,
    userPhotoUrl: String?,
    userDisplayName: String,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity

    val viewModel: StudioViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                StudioViewModel(
                    repository = ProjectRepository(db),
                    aiDirector = AiDirectorService(app),
                    ttsSynthesizer = TtsAudioSynthesizer(app),
                    videoRenderer = VideoRenderer(app),
                    youTubeService = YouTubeApiService(),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val projectsState by viewModel.projectsState.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val pipeline by viewModel.pipeline.collectAsStateWithLifecycle()
    val youtubeState by viewModel.youtube.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(StudioTab.STUDIO) }
    var showPublishSheet by remember { mutableStateOf(false) }
    var showSignOutDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val youtubeConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (activity != null) {
            viewModel.handleYouTubeResolutionResult(activity, result.data)
        }
    }

    LaunchedEffect(youtubeState.pendingResolution) {
        val pi = youtubeState.pendingResolution
        if (pi != null) {
            viewModel.clearYouTubeResolution()
            youtubeConsentLauncher.launch(IntentSenderRequest.Builder(pi).build())
        }
    }

    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = { Text("Sign Out?") },
            text = { Text("Signed in as $userDisplayName. Your projects remain synced to your cloud account.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        onSignOut()
                    }
                ) {
                    Text("Sign Out", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showPublishSheet && activeProject != null) {
        YouTubePublishSheet(
            project = activeProject!!,
            youtubeState = youtubeState,
            onConnectYouTube = { act -> viewModel.connectYouTubeChannel(act) },
            onUpload = { privacy -> viewModel.uploadActiveProjectToYouTube(privacy) },
            onDismiss = { showPublishSheet = false }
        )
    }

    BackHandler(enabled = currentTab != StudioTab.STUDIO) {
        currentTab = StudioTab.STUDIO
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "AutoTube Studio",
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    actions = {
                        if (!userPhotoUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = userPhotoUrl,
                                contentDescription = "Account avatar",
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                            )
                        }
                        IconButton(
                            onClick = { showSignOutDialog = true },
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Icon(Icons.Filled.Logout, contentDescription = "Sign out")
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        StudioTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        StudioTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        StudioTab.STUDIO -> CreateStudioScreen(
                            pipeline = pipeline,
                            youtubeState = youtubeState,
                            onConnectYouTube = { act -> viewModel.connectYouTubeChannel(act) },
                            onLaunchAutomation = { topic, lang, ratio, lengthPreset, render, upload, privacy ->
                                viewModel.createAndAutomateVideo(
                                    topic = topic,
                                    language = lang,
                                    aspectRatio = ratio,
                                    lengthPreset = lengthPreset,
                                    autoRender = render,
                                    autoUpload = upload,
                                    privacy = privacy,
                                    activity = activity,
                                    onNavigateToEditor = { currentTab = StudioTab.EDITOR }
                                )
                            },
                            onClearError = { viewModel.clearPipelineError() }
                        )

                        StudioTab.EDITOR -> VideoEditorScreen(
                            project = activeProject,
                            pipeline = pipeline,
                            onGoToStudio = { currentTab = StudioTab.STUDIO },
                            onUpdateProject = { viewModel.updateActiveProjectLocal(it) },
                            onUpdateScene = { idx, nar, cap, dur, mot, tr ->
                                viewModel.updateScene(idx, nar, cap, dur, mot, tr)
                            },
                            onMoveScene = { idx, delta -> viewModel.moveScene(idx, delta) },
                            onRemoveScene = { idx -> viewModel.removeScene(idx) },
                            onAddScene = { viewModel.addScene() },
                            onRegenSceneArt = { idx -> viewModel.regenerateSceneArtwork(idx) },
                            onSaveEdits = { viewModel.saveActiveProjectEdits() },
                            onRenderMp4 = { viewModel.renderActiveProject() },
                            onOpenPublishSheet = {
                                viewModel.clearYouTubeError()
                                showPublishSheet = true
                            },
                            onRegenThumbnail = { viewModel.regenerateThumbnailWithAi() },
                            onApplyThumbHeadline = { viewModel.recomposeThumbnailHeadline(it) },
                            onRefreshViralMetadata = { viewModel.regenerateViralMetadata() },
                            onAddHashtag = { viewModel.addHashtag(it) },
                            onRemoveHashtag = { viewModel.removeHashtag(it) },
                            onDuplicateProject = { proj ->
                                viewModel.duplicateUploadedProject(proj) {
                                    currentTab = StudioTab.EDITOR
                                }
                            },
                            onNotify = { msg ->
                                viewModel.showBanner(msg)
                            }
                        )

                        StudioTab.LIBRARY -> ProjectsLibraryScreen(
                            projectsState = projectsState,
                            onOpenProject = { proj ->
                                viewModel.selectProject(proj)
                                currentTab = StudioTab.EDITOR
                            },
                            onDuplicateProject = { proj ->
                                viewModel.duplicateUploadedProject(proj) {
                                    currentTab = StudioTab.EDITOR
                                }
                            },
                            onDeleteProject = { id -> viewModel.deleteProject(id) },
                            onGoToStudio = { currentTab = StudioTab.STUDIO }
                        )
                    }
                }
            }
        }
    }
}
