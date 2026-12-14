package com.pdfreader.app.reader

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pdfreader.app.R
import com.pdfreader.app.data.recents.RecentDocumentEntity
import com.pdfreader.app.data.signatures.SavedSignature
import com.pdfreader.app.model.PdfAttachment
import com.pdfreader.app.model.PdfFormField
import com.pdfreader.app.model.PdfOutlineItem
import com.pdfreader.app.model.PdfSearchMatch
import com.pdfreader.app.model.SignatureVerificationResult
import com.pdfreader.app.signing.SigningIdentity

/**
 * Google Sign-In/cloud sync is configured end-to-end (auth, Firestore/Storage rules,
 * [com.pdfreader.app.cloud.CloudSyncRepository]) but actual document sync was never wired
 * into this UI — there is no control that uploads/downloads a document, only sign-in/out.
 * Hidden for now rather than removed, so re-enabling it later is a one-line flip once sync
 * is actually wired up; the underlying code is untouched.
 */
private const val CLOUD_SYNC_FEATURE_ENABLED = false

private const val MIN_ZOOM_SCALE = 1f
private const val MAX_ZOOM_SCALE = 5f
private const val MARKER_RADIUS_DP = 6f
private const val SWIPE_THRESHOLD_FRACTION = 0.15f

/** Tap-hit tolerance (fraction of page width/height) for selecting an existing note marker. */
private const val NOTE_HIT_RADIUS_FRACTION = 0.035f

/**
 * Auto-sizing mode for the current page in single-page layout (PDF-002). [WIDTH] scales the
 * page to the container's width (may overflow vertically, matching this app's previous
 * fixed-approximation behavior); [PAGE] scales to fit the whole page within the container,
 * letterboxing if the aspect ratios differ. Purely a display concern — not plumbed into
 * [ReaderViewModel], which renders the same bitmap either way.
 */
private enum class PageFitMode { WIDTH, PAGE }

/**
 * A [TextButton] whose label is also set as its own merged [contentDescription] (real-device
 * TalkBack testing, 2026-11-04, found that this app's plain `TextButton { Text(label) }` does
 * not expose the label to accessibility services — the clickable node's own text/content-desc
 * comes back empty, and the label only exists on a separate non-actionable child node, so
 * TalkBack announces just "Button" with no label). Toolbar/navigation actions use this instead
 * of a raw [TextButton] so the button itself always carries a readable description.
 */
@Composable
private fun ToolbarTextButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier.semantics(mergeDescendants = true) { contentDescription = label }) {
        Text(label)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onOpenDocumentClick: () -> Unit,
    onExportAnnotatedCopyClick: (suggestedName: String) -> Unit,
    onMergeDocumentClick: () -> Unit,
    onImportSignatureImageClick: () -> Unit,
    onSignWithIdentityClick: (alias: String, suggestedName: String) -> Unit,
    onImportPkcs12Click: () -> Unit,
    onPkcs12PasswordSubmittedClick: (password: CharArray, suggestedName: String) -> Unit,
    onInsertDocumentClick: () -> Unit,
    onExtractCurrentPageClick: (suggestedName: String) -> Unit,
    onExtractAttachmentClick: (name: String) -> Unit,
    onExtractAllAttachmentsClick: () -> Unit,
    /**
     * DEC-004 (`docs/DECISIONS_AND_OPEN_QUESTIONS.md`): drives the bottom banner ad. Null
     * (the default) renders no ad at all — used by every existing test/preview of this
     * screen, which have no [com.pdfreader.app.ads.ConsentManager] to supply.
     */
    canRequestAds: kotlinx.coroutines.flow.StateFlow<Boolean>? = null,
    /**
     * PDF-011/DEC-003: current signed-in cloud account, if any. Null (the default) — used by
     * every existing test/preview of this screen — renders the signed-out state.
     */
    cloudUser: com.pdfreader.app.cloud.CloudUser? = null,
    onSignInClick: () -> Unit = {},
    onSignOutClick: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsState()
    val layoutMode by viewModel.layoutMode.collectAsState()
    val exportState by viewModel.exportState.collectAsState()
    val signState by viewModel.signState.collectAsState()
    val extractState by viewModel.extractState.collectAsState()
    val attachmentExtractState by viewModel.attachmentExtractState.collectAsState()
    val printState by viewModel.printState.collectAsState()
    val pageOpMessage by viewModel.pageOpMessage.collectAsState()
    val pageOpInProgress by viewModel.pageOpInProgress.collectAsState()
    val recentDocuments by viewModel.recentDocuments.collectAsState()
    val savedSignatures by viewModel.savedSignatures.collectAsState()
    val signingIdentities by viewModel.signingIdentities.collectAsState()
    val pkcs12AwaitingPassword by viewModel.pkcs12AwaitingPassword.collectAsState()
    val insertAwaitingPosition by viewModel.insertAwaitingPosition.collectAsState()
    val passwordRequired by viewModel.passwordRequired.collectAsState()
    val passwordError by viewModel.passwordError.collectAsState()
    val searchResults by viewModel.searchResults.collectAsState()
    val fullScreen by viewModel.fullScreen.collectAsState()
    // Issue 6 fix: previously nothing intercepted Back while in fullscreen, so it fell through
    // to whatever the system/Activity default is (closing the screen) instead of exiting
    // fullscreen first.
    androidx.activity.compose.BackHandler(enabled = fullScreen) { viewModel.toggleFullScreen() }
    val lastPlacementForDocument by viewModel.lastPlacementForDocument.collectAsState()
    var showToolbarMenu by remember { mutableStateOf(false) }
    var showRecentMenu by remember { mutableStateOf(false) }
    var showAccountMenu by remember { mutableStateOf(false) }
    var showPageMenu by remember { mutableStateOf(false) }
    var showSignMenu by remember { mutableStateOf(false) }
    var showDigitalSignMenu by remember { mutableStateOf(false) }
    var showPropertiesDialog by remember { mutableStateOf(false) }
    var showDrawSignatureDialog by remember { mutableStateOf(false) }
    var showTypeSignatureDialog by remember { mutableStateOf(false) }
    var showCreateIdentityDialog by remember { mutableStateOf(false) }
    var showSignatureStatusDialog by remember { mutableStateOf(false) }
    var showMovePageDialog by remember { mutableStateOf(false) }
    var showFormFieldsDialog by remember { mutableStateOf(false) }
    var showAttachmentsDialog by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showOutlineDialog by remember { mutableStateOf(false) }
    var annotateMode by rememberSaveable { mutableStateOf(false) }
    var highlightMode by rememberSaveable { mutableStateOf(false) }
    var signatureMode by rememberSaveable { mutableStateOf(false) }
    var fitMode by rememberSaveable { mutableStateOf(PageFitMode.WIDTH) }
    // Issue 10 fix: stay on Fit Width in landscape too, so the page renders at full app width
    // (readable) rather than shrinking to a thumbnail to keep the whole page visible. A page
    // taller than the landscape viewport then needs scrolling to reach its lower half — handled
    // by ZoomablePdfPage aligning to the page's top on rotation (see isLandscape below) instead
    // of centering it, so the top is what's visible first and the user pans down for the rest.
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var pendingNoteTap by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var viewingNote by remember { mutableStateOf<NoteMarker?>(null) }
    var editingNote by remember { mutableStateOf<NoteMarker?>(null) }

    Scaffold(
        topBar = {
            if (fullScreen) return@Scaffold
            TopAppBar(
                modifier = Modifier.statusBarsPadding(),
                title = {
                    val pageLabel = (state as? ReaderUiState.Loaded)?.let {
                        stringResource(R.string.reader_page_label, it.pageIndex + 1, it.pageCount)
                    } ?: stringResource(R.string.app_name)
                    Text(pageLabel)
                },
                actions = {
                    // Issue 11 fix: the action set below can exceed ~13 buttons once a document
                    // has forms, attachments or an outline. A horizontally-scrolling Row ate the
                    // toolbar's full width/height permanently, which left little room for the
                    // page in landscape. Collapsing everything behind one "Menu" button frees
                    // that space in both orientations; the dropdown lists every action vertically
                    // (scrollable) so nothing is unreachable.
                    ToolbarTextButton(
                        label = stringResource(R.string.reader_more_actions),
                        onClick = { showToolbarMenu = true },
                    )
                    DropdownMenu(expanded = showToolbarMenu, onDismissRequest = { showToolbarMenu = false }) {
                    val loaded = state as? ReaderUiState.Loaded
                    if (loaded != null) {
                        ToolbarTextButton(
                            label = stringResource(R.string.reader_properties_action),
                            onClick = { showToolbarMenu = false; showPropertiesDialog = true },
                        )
                        ToolbarTextButton(
                            label = if (layoutMode == PageLayoutMode.SINGLE) {
                                stringResource(R.string.reader_mode_continuous)
                            } else {
                                stringResource(R.string.reader_mode_single)
                            },
                            onClick = {
                                showToolbarMenu = false
                                viewModel.toggleLayoutMode()
                            },
                        )
                        if (layoutMode == PageLayoutMode.SINGLE) {
                            ToolbarTextButton(
                                label = if (fitMode == PageFitMode.WIDTH) {
                                    stringResource(R.string.reader_fit_page)
                                } else {
                                    stringResource(R.string.reader_fit_width)
                                },
                                onClick = {
                                    showToolbarMenu = false
                                    fitMode = if (fitMode == PageFitMode.WIDTH) PageFitMode.PAGE else PageFitMode.WIDTH
                                },
                            )
                        }
                        if (loaded.signatureVerifications.isNotEmpty()) {
                            ToolbarTextButton(
                                label = stringResource(R.string.reader_signature_status_action),
                                onClick = { showToolbarMenu = false; showSignatureStatusDialog = true },
                            )
                        }
                        if (loaded.canAnnotate && layoutMode == PageLayoutMode.SINGLE) {
                            ToolbarTextButton(
                                label = if (annotateMode) {
                                    stringResource(R.string.reader_annotate_done)
                                } else {
                                    stringResource(R.string.reader_annotate_start)
                                },
                                onClick = {
                                    showToolbarMenu = false
                                    annotateMode = !annotateMode
                                    if (annotateMode) {
                                        signatureMode = false
                                        highlightMode = false
                                    }
                                },
                            )
                            ToolbarTextButton(
                                label = if (highlightMode) {
                                    stringResource(R.string.reader_highlight_done)
                                } else {
                                    stringResource(R.string.reader_highlight_start)
                                },
                                onClick = {
                                    showToolbarMenu = false
                                    highlightMode = !highlightMode
                                    if (highlightMode) {
                                        signatureMode = false
                                        annotateMode = false
                                    }
                                },
                            )
                            if (loaded.canUndoAnnotation) {
                                ToolbarTextButton(
                                    label = stringResource(R.string.reader_annotation_undo),
                                    onClick = { showToolbarMenu = false; viewModel.undoLastAnnotation() },
                                )
                            }
                            ToolbarTextButton(
                                label = stringResource(R.string.reader_export_action),
                                onClick = {
                                    showToolbarMenu = false
                                    val baseName = loaded.documentMetadata?.displayName
                                        ?.removeSuffix(".pdf")
                                        ?: "document"
                                    onExportAnnotatedCopyClick("$baseName-annotated.pdf")
                                },
                            )
                            ToolbarTextButton(
                                label = stringResource(R.string.reader_print_action),
                                onClick = {
                                    showToolbarMenu = false
                                    val baseName = loaded.documentMetadata?.displayName ?: "document.pdf"
                                    viewModel.requestPrint(baseName)
                                },
                            )
                            Box {
                                ToolbarTextButton(
                                    label = stringResource(R.string.reader_page_menu_action),
                                    onClick = { showPageMenu = true },
                                )
                                PageOpsMenu(
                                    expanded = showPageMenu,
                                    onDismiss = { showPageMenu = false },
                                    onRotate = {
                                        showPageMenu = false
                                        showToolbarMenu = false
                                        viewModel.rotateCurrentPage()
                                    },
                                    onDelete = {
                                        showPageMenu = false
                                        showToolbarMenu = false
                                        viewModel.deleteCurrentPage()
                                    },
                                    onMerge = {
                                        showPageMenu = false
                                        showToolbarMenu = false
                                        onMergeDocumentClick()
                                    },
                                    onMove = {
                                        showPageMenu = false
                                        showToolbarMenu = false
                                        showMovePageDialog = true
                                    },
                                    onInsert = {
                                        showPageMenu = false
                                        showToolbarMenu = false
                                        onInsertDocumentClick()
                                    },
                                    onExtract = {
                                        showPageMenu = false
                                        showToolbarMenu = false
                                        val baseName = loaded.documentMetadata?.displayName
                                            ?.removeSuffix(".pdf")
                                            ?: "document"
                                        onExtractCurrentPageClick("$baseName-page${loaded.pageIndex + 1}.pdf")
                                    },
                                )
                            }
                            Box {
                                ToolbarTextButton(
                                    label = if (signatureMode) {
                                        stringResource(R.string.reader_signature_done)
                                    } else {
                                        stringResource(R.string.reader_signature_action)
                                    },
                                    onClick = {
                                        if (signatureMode) {
                                            showToolbarMenu = false
                                            signatureMode = false
                                        } else {
                                            showSignMenu = true
                                        }
                                    },
                                )
                                SignatureMenu(
                                    expanded = showSignMenu,
                                    savedSignatures = savedSignatures,
                                    onDismiss = { showSignMenu = false },
                                    onDrawNew = {
                                        showSignMenu = false
                                        showToolbarMenu = false
                                        showDrawSignatureDialog = true
                                    },
                                    onTypeNew = {
                                        showSignMenu = false
                                        showToolbarMenu = false
                                        showTypeSignatureDialog = true
                                    },
                                    onImportNew = {
                                        showSignMenu = false
                                        showToolbarMenu = false
                                        onImportSignatureImageClick()
                                    },
                                    onSelect = { id ->
                                        showSignMenu = false
                                        showToolbarMenu = false
                                        viewModel.selectSignature(id)
                                        signatureMode = true
                                        annotateMode = false
                                        highlightMode = false
                                    },
                                    onDelete = viewModel::deleteSignature,
                                )
                            }
                            if (lastPlacementForDocument != null && savedSignatures.isNotEmpty() && !signatureMode) {
                                ToolbarTextButton(
                                    label = stringResource(R.string.reader_signature_place_last_position),
                                    onClick = {
                                        showToolbarMenu = false
                                        viewModel.selectSignature(savedSignatures.last().id)
                                        viewModel.placeSignatureAtLastPosition()
                                    },
                                )
                            }
                            Box {
                                ToolbarTextButton(
                                    label = stringResource(R.string.reader_digital_sign_action),
                                    onClick = { showDigitalSignMenu = true },
                                )
                                val baseName = loaded.documentMetadata?.displayName
                                    ?.removeSuffix(".pdf")
                                    ?: "document"
                                DigitalSignMenu(
                                    expanded = showDigitalSignMenu,
                                    signingIdentities = signingIdentities,
                                    onDismiss = { showDigitalSignMenu = false },
                                    onCreateNewIdentity = {
                                        showDigitalSignMenu = false
                                        showToolbarMenu = false
                                        showCreateIdentityDialog = true
                                    },
                                    onSignWithIdentity = { alias ->
                                        showDigitalSignMenu = false
                                        showToolbarMenu = false
                                        onSignWithIdentityClick(alias, "$baseName-signed.pdf")
                                    },
                                    onDeleteIdentity = viewModel::deleteSigningIdentity,
                                    onImportPkcs12 = {
                                        showDigitalSignMenu = false
                                        showToolbarMenu = false
                                        onImportPkcs12Click()
                                    },
                                )
                            }
                            if (loaded.formFields.isNotEmpty()) {
                                ToolbarTextButton(
                                    label = stringResource(R.string.reader_forms_action),
                                    onClick = { showToolbarMenu = false; showFormFieldsDialog = true },
                                )
                            }
                            if (loaded.attachments.isNotEmpty()) {
                                ToolbarTextButton(
                                    label = stringResource(R.string.reader_attachments_action),
                                    onClick = { showToolbarMenu = false; showAttachmentsDialog = true },
                                )
                            }
                            ToolbarTextButton(
                                label = stringResource(R.string.reader_search_action),
                                onClick = { showToolbarMenu = false; showSearchDialog = true },
                            )
                            if (loaded.outline.isNotEmpty()) {
                                ToolbarTextButton(
                                    label = stringResource(R.string.reader_outline_action),
                                    onClick = { showToolbarMenu = false; showOutlineDialog = true },
                                )
                            }
                            ToolbarTextButton(
                                label = if (fullScreen) {
                                    stringResource(R.string.reader_fullscreen_exit)
                                } else {
                                    stringResource(R.string.reader_fullscreen_enter)
                                },
                                onClick = { showToolbarMenu = false; viewModel.toggleFullScreen() },
                            )
                        }
                    }
                    if (CLOUD_SYNC_FEATURE_ENABLED) {
                        Box {
                            ToolbarTextButton(
                                label = cloudUser?.email ?: cloudUser?.displayName
                                    ?: stringResource(R.string.reader_account_signed_out),
                                onClick = { showAccountMenu = true },
                            )
                            AccountMenu(
                                expanded = showAccountMenu,
                                cloudUser = cloudUser,
                                onDismiss = { showAccountMenu = false },
                                onSignInClick = {
                                    showAccountMenu = false
                                    showToolbarMenu = false
                                    onSignInClick()
                                },
                                onSignOutClick = {
                                    showAccountMenu = false
                                    showToolbarMenu = false
                                    onSignOutClick()
                                },
                            )
                        }
                    }
                    Box {
                        ToolbarTextButton(
                            label = stringResource(R.string.reader_recent_action),
                            onClick = { showRecentMenu = true },
                        )
                        RecentDocumentsMenu(
                            expanded = showRecentMenu,
                            recentDocuments = recentDocuments,
                            onDismiss = { showRecentMenu = false },
                            onDocumentSelected = { uri ->
                                showRecentMenu = false
                                showToolbarMenu = false
                                viewModel.openRecentDocument(uri)
                            },
                            onClearHistory = {
                                showRecentMenu = false
                                showToolbarMenu = false
                                viewModel.clearRecentDocuments()
                            },
                        )
                    }
                    ToolbarTextButton(
                        label = stringResource(R.string.reader_open_action),
                        onClick = {
                            showToolbarMenu = false
                            onOpenDocumentClick()
                        },
                    )
                    }
                },
            )
        },
        bottomBar = {
            if (!fullScreen) {
                // Issue 2 fix: targetSdk 35+ forces edge-to-edge, so content is no longer
                // automatically kept clear of the system (gesture or 3-button) navigation bar —
                // without this padding the banner ad's lower portion renders underneath it and
                // is both visually clipped and untappable at its true bottom edge.
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.navigationBarsPadding(),
                ) {
                    if (state is ReaderUiState.Loaded && layoutMode == PageLayoutMode.SINGLE) {
                        PageNavigationBar(
                            onPrevious = viewModel::previousPage,
                            onNext = viewModel::nextPage,
                            compact = isLandscape,
                        )
                    }
                    // DEC-004: single banner ad at the bottom of the reader screen.
                    canRequestAds?.let { com.pdfreader.app.ads.BannerAdView(canRequestAds = it) }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (val current = state) {
                is ReaderUiState.Loading -> {
                    val loadingLabel = stringResource(R.string.reader_loading)
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .semantics { contentDescription = loadingLabel },
                    )
                }

                is ReaderUiState.Error -> {
                    Text(
                        text = current.error.userMessage,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }

                is ReaderUiState.Empty -> {
                    HomeEmptyState(
                        recentDocuments = recentDocuments,
                        onOpenDocumentClick = onOpenDocumentClick,
                        onDocumentSelected = viewModel::openRecentDocument,
                    )
                }

                is ReaderUiState.Loaded -> {
                    androidx.compose.foundation.layout.Column(modifier = Modifier.fillMaxSize()) {
                        if (current.pageCount > 1 && !isLandscape) {
                            ThumbnailStrip(
                                pageCount = current.pageCount,
                                currentPageIndex = current.pageIndex,
                                viewModel = viewModel,
                                onPageSelected = viewModel::jumpToPage,
                            )
                        }
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (layoutMode == PageLayoutMode.SINGLE) {
                                ZoomablePdfPage(
                                    state = current,
                                    fitMode = fitMode,
                                    isLandscape = isLandscape,
                                    tapModeActive = annotateMode || signatureMode || highlightMode,
                                    showAnnotationMarkers = annotateMode,
                                    onSwipeNext = viewModel::nextPage,
                                    onSwipePrevious = viewModel::previousPage,
                                    onViewportWidthChanged = viewModel::updateViewportWidthPx,
                                    onTap = { xFraction, yFraction ->
                                        if (annotateMode) {
                                            // Issue 7 fix: a tap near an existing marker opens
                                            // that note (view/edit/delete) instead of always
                                            // creating a new one on top of it.
                                            val hit = current.annotationMarkers.minByOrNull {
                                                val dx = it.xFraction - xFraction
                                                val dy = it.yFraction - yFraction
                                                dx * dx + dy * dy
                                            }?.takeIf {
                                                val dx = it.xFraction - xFraction
                                                val dy = it.yFraction - yFraction
                                                dx * dx + dy * dy < NOTE_HIT_RADIUS_FRACTION * NOTE_HIT_RADIUS_FRACTION
                                            }
                                            if (hit != null) {
                                                viewingNote = hit
                                            } else {
                                                pendingNoteTap = xFraction to yFraction
                                            }
                                        } else if (signatureMode) {
                                            // Issue 4 fix: a signature placement is a one-shot
                                            // action — without exiting signature mode here,
                                            // every further tap on the page would stamp another
                                            // copy of the same signature using the still-active
                                            // selection.
                                            viewModel.placeSignatureAt(xFraction, yFraction)
                                            signatureMode = false
                                        } else if (highlightMode) {
                                            viewModel.addHighlightAt(xFraction, yFraction)
                                        }
                                    },
                                )
                            } else {
                                ContinuousPdfPages(pageCount = current.pageCount, viewModel = viewModel)
                            }
                        }
                    }
                }
            }

            androidx.compose.foundation.layout.Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
            ) {
                if (pageOpInProgress) {
                    PageOpProgressBanner(onCancel = viewModel::cancelPageOp)
                }
                PageOpMessageBanner(message = pageOpMessage, onDismiss = viewModel::acknowledgePageOpMessage)
                ExportStateBanner(exportState = exportState, onDismiss = viewModel::acknowledgeExportState)
                SignStateBanner(signState = signState, onDismiss = viewModel::acknowledgeSignState)
                ExtractStateBanner(extractState = extractState, onDismiss = viewModel::acknowledgeExtractState)
                AttachmentExtractStateBanner(
                    extractState = attachmentExtractState,
                    onDismiss = viewModel::acknowledgeAttachmentExtractState,
                )
                PrintStateBanner(printState = printState, onDismiss = viewModel::acknowledgePrintState)
            }

            // Issue 6 fix: the toolbar (and its own exit-fullscreen button) is hidden entirely
            // while fullScreen is true, so without this there was no on-screen control left to
            // leave fullscreen — only Back (now handled above) could do it.
            if (fullScreen) {
                TextButton(
                    onClick = { viewModel.toggleFullScreen() },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp),
                ) {
                    Text(stringResource(R.string.reader_fullscreen_exit))
                }
            }
        }

        val loadedState = state as? ReaderUiState.Loaded
        if (showPropertiesDialog && loadedState != null) {
            DocumentPropertiesDialog(
                state = loadedState,
                onDismiss = { showPropertiesDialog = false },
            )
        }
        if (showDrawSignatureDialog) {
            DrawSignatureDialog(
                onDismiss = { showDrawSignatureDialog = false },
                onSave = { bitmap ->
                    viewModel.saveSignature(bitmap)
                    showDrawSignatureDialog = false
                },
            )
        }
        if (showTypeSignatureDialog) {
            TypeSignatureDialog(
                onDismiss = { showTypeSignatureDialog = false },
                onSave = { bitmap ->
                    viewModel.saveSignature(bitmap)
                    showTypeSignatureDialog = false
                },
            )
        }
        if (showCreateIdentityDialog) {
            CreateSigningIdentityDialog(
                onDismiss = { showCreateIdentityDialog = false },
                onCreate = { displayName ->
                    viewModel.createSigningIdentity(displayName)
                    showCreateIdentityDialog = false
                },
            )
        }
        if (pkcs12AwaitingPassword) {
            val baseName = loadedState?.documentMetadata?.displayName?.removeSuffix(".pdf") ?: "document"
            Pkcs12PasswordDialog(
                onDismiss = { viewModel.cancelPkcs12Import() },
                onSubmit = { password -> onPkcs12PasswordSubmittedClick(password, "$baseName-signed.pdf") },
            )
        }
        if (showSignatureStatusDialog && loadedState != null) {
            SignatureVerificationDialog(
                results = loadedState.signatureVerifications,
                onDismiss = { showSignatureStatusDialog = false },
            )
        }
        if (showMovePageDialog && loadedState != null) {
            MovePageDialog(
                currentPageNumber = loadedState.pageIndex + 1,
                pageCount = loadedState.pageCount,
                onDismiss = { showMovePageDialog = false },
                onMove = { targetPageNumber ->
                    viewModel.movePageTo(targetPageNumber)
                    showMovePageDialog = false
                },
            )
        }
        val noteTap = pendingNoteTap
        if (noteTap != null) {
            NoteTextDialog(
                onDismiss = { pendingNoteTap = null },
                onSave = { text ->
                    viewModel.addNoteAt(noteTap.first, noteTap.second, text)
                    pendingNoteTap = null
                },
            )
        }
        val viewedNote = viewingNote
        if (viewedNote != null && loadedState != null) {
            NoteViewDialog(
                marker = viewedNote,
                onDismiss = { viewingNote = null },
                onEdit = {
                    viewingNote = null
                    editingNote = viewedNote
                },
                onDelete = {
                    viewModel.deleteNote(loadedState.pageIndex, viewedNote)
                    viewingNote = null
                },
            )
        }
        val editedNote = editingNote
        if (editedNote != null && loadedState != null) {
            NoteTextDialog(
                initialText = editedNote.text,
                onDismiss = { editingNote = null },
                onSave = { text ->
                    viewModel.editNoteText(loadedState.pageIndex, editedNote, text)
                    editingNote = null
                },
            )
        }
        if (insertAwaitingPosition && loadedState != null) {
            InsertPositionDialog(
                pageCount = loadedState.pageCount,
                onDismiss = { viewModel.cancelInsert() },
                onInsert = { targetPageNumber -> viewModel.insertDocumentAt(targetPageNumber) },
            )
        }
        if (passwordRequired) {
            PasswordPromptDialog(
                errorMessage = passwordError,
                onDismiss = { viewModel.cancelPasswordPrompt() },
                onSubmit = { password -> viewModel.submitPassword(password) },
            )
        }
        if (showFormFieldsDialog && loadedState != null) {
            FormFieldsDialog(
                fields = loadedState.formFields,
                onDismiss = { showFormFieldsDialog = false },
                onSave = { fullyQualifiedName, value -> viewModel.setFormFieldValue(fullyQualifiedName, value) },
            )
        }
        if (showAttachmentsDialog && loadedState != null) {
            AttachmentsDialog(
                attachments = loadedState.attachments,
                onDismiss = { showAttachmentsDialog = false },
                onExtract = { name ->
                    showAttachmentsDialog = false
                    onExtractAttachmentClick(name)
                },
                onExtractAll = {
                    showAttachmentsDialog = false
                    onExtractAllAttachmentsClick()
                },
            )
        }
        if (showSearchDialog) {
            SearchDialog(
                results = searchResults,
                onQueryChanged = { query -> viewModel.searchText(query) },
                onResultSelected = { pageIndex ->
                    showSearchDialog = false
                    viewModel.jumpToPage(pageIndex)
                },
                onDismiss = {
                    showSearchDialog = false
                    viewModel.clearSearchResults()
                },
            )
        }
        if (showOutlineDialog && loadedState != null) {
            OutlineDialog(
                outline = loadedState.outline,
                onItemSelected = { pageIndex ->
                    showOutlineDialog = false
                    viewModel.jumpToPage(pageIndex)
                },
                onDismiss = { showOutlineDialog = false },
            )
        }
    }
}

@Composable
private fun ExportStateBanner(exportState: ExportState, modifier: Modifier = Modifier, onDismiss: () -> Unit) {
    when (exportState) {
        is ExportState.Idle -> Unit
        is ExportState.Saving -> Snackbar(modifier = modifier) { Text(stringResource(R.string.reader_export_saving)) }
        is ExportState.Success -> {
            Snackbar(modifier = modifier, action = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } }) {
                Text(stringResource(R.string.reader_export_success))
            }
        }
        is ExportState.Failure -> {
            Snackbar(modifier = modifier, action = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } }) {
                Text(exportState.reason)
            }
        }
    }
}

@Composable
private fun SignStateBanner(signState: ExportState, modifier: Modifier = Modifier, onDismiss: () -> Unit) {
    when (signState) {
        is ExportState.Idle -> Unit
        is ExportState.Saving -> Snackbar(modifier = modifier) { Text(stringResource(R.string.digital_sign_saving)) }
        is ExportState.Success -> {
            Snackbar(modifier = modifier, action = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } }) {
                Text(stringResource(R.string.digital_sign_success))
            }
        }
        is ExportState.Failure -> {
            Snackbar(modifier = modifier, action = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } }) {
                Text(signState.reason)
            }
        }
    }
}

@Composable
private fun ExtractStateBanner(extractState: ExportState, modifier: Modifier = Modifier, onDismiss: () -> Unit) {
    when (extractState) {
        is ExportState.Idle -> Unit
        is ExportState.Saving -> Snackbar(modifier = modifier) { Text(stringResource(R.string.extract_saving)) }
        is ExportState.Success -> {
            Snackbar(modifier = modifier, action = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } }) {
                Text(stringResource(R.string.extract_success))
            }
        }
        is ExportState.Failure -> {
            Snackbar(modifier = modifier, action = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } }) {
                Text(extractState.reason)
            }
        }
    }
}

/**
 * [PrintState.Ready] is intentionally silent here — by the time it arrives, the system
 * print dialog is about to appear (or already has), so a snackbar for it would just be
 * noise. Only the preparing/failure states need feedback.
 */
@Composable
private fun PrintStateBanner(printState: PrintState, modifier: Modifier = Modifier, onDismiss: () -> Unit) {
    when (printState) {
        is PrintState.Idle, is PrintState.Ready -> Unit
        is PrintState.Preparing -> Snackbar(modifier = modifier) { Text(stringResource(R.string.reader_print_preparing)) }
        is PrintState.Failure -> {
            Snackbar(modifier = modifier, action = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } }) {
                Text(printState.reason)
            }
        }
    }
}

@Composable
private fun AttachmentExtractStateBanner(extractState: ExportState, modifier: Modifier = Modifier, onDismiss: () -> Unit) {
    when (extractState) {
        is ExportState.Idle -> Unit
        is ExportState.Saving -> Snackbar(modifier = modifier) { Text(stringResource(R.string.attachment_extract_saving)) }
        is ExportState.Success -> {
            Snackbar(modifier = modifier, action = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } }) {
                Text(stringResource(R.string.attachment_extract_success))
            }
        }
        is ExportState.Failure -> {
            Snackbar(modifier = modifier, action = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } }) {
                Text(extractState.reason)
            }
        }
    }
}

@Composable
private fun PageOpMessageBanner(message: String?, onDismiss: () -> Unit) {
    if (message != null) {
        Snackbar(action = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } }) {
            Text(message)
        }
    }
}

/** Shown while a merge/insert (PDF-006) is reading a whole second document — see [ReaderViewModel.pageOpInProgress]. */
@Composable
private fun PageOpProgressBanner(onCancel: () -> Unit) {
    Snackbar(
        action = { TextButton(onClick = onCancel) { Text(stringResource(R.string.reader_page_op_cancel)) } },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp))
            Text(
                stringResource(R.string.reader_page_op_in_progress),
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

/** Page-operations menu (PDF-006): rotate/delete/move the current page, or merge another document in. */
@Composable
private fun PageOpsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onRotate: () -> Unit,
    onDelete: () -> Unit,
    onMerge: () -> Unit,
    onMove: () -> Unit,
    onInsert: () -> Unit,
    onExtract: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text(stringResource(R.string.reader_page_rotate)) }, onClick = onRotate)
        DropdownMenuItem(text = { Text(stringResource(R.string.reader_page_delete)) }, onClick = onDelete)
        DropdownMenuItem(text = { Text(stringResource(R.string.reader_page_move)) }, onClick = onMove)
        DropdownMenuItem(text = { Text(stringResource(R.string.reader_page_merge)) }, onClick = onMerge)
        DropdownMenuItem(text = { Text(stringResource(R.string.reader_page_insert)) }, onClick = onInsert)
        DropdownMenuItem(text = { Text(stringResource(R.string.reader_page_extract)) }, onClick = onExtract)
    }
}

/**
 * Lets the user move the current page to a new 1-based position (PDF-006). A plain numeric
 * target rather than drag-and-drop on the thumbnail strip: `movePage` only affects
 * [ReaderViewModel]'s edit engine, not the live-rendered page bitmaps (same staged pattern as
 * delete/merge, see `planning/ADR.md` ADR-011/ADR-017) — dragging thumbnails that don't
 * actually move would be more confusing than a direct "move to position N" control.
 */
@Composable
private fun MovePageDialog(currentPageNumber: Int, pageCount: Int, onDismiss: () -> Unit, onMove: (targetPageNumber: Int) -> Unit) {
    var targetText by rememberSaveable(currentPageNumber) { mutableStateOf(currentPageNumber.toString()) }
    val target = targetText.toIntOrNull()
    val targetIsValid = target != null && target in 1..pageCount

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.move_page_title, currentPageNumber, pageCount)) },
        text = {
            OutlinedTextField(
                value = targetText,
                onValueChange = { targetText = it.filter(Char::isDigit) },
                singleLine = true,
                label = { Text(stringResource(R.string.move_page_label, pageCount)) },
                isError = !targetIsValid,
            )
        },
        confirmButton = {
            TextButton(enabled = targetIsValid && target != currentPageNumber, onClick = { onMove(target!!) }) {
                Text(stringResource(R.string.move_page_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.move_page_cancel)) }
        },
    )
}

/**
 * Asks for the text of a note annotation (PDF-005) — pre-filled with the same default the
 * ViewModel otherwise falls back to when none is given, or with [initialText] when editing an
 * existing note (Issue 7 fix).
 */
@Composable
private fun NoteTextDialog(initialText: String? = null, onDismiss: () -> Unit, onSave: (text: String) -> Unit) {
    val defaultText = initialText ?: stringResource(R.string.note_text_default)
    var text by rememberSaveable { mutableStateOf(defaultText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.note_text_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(stringResource(R.string.note_text_label)) },
            )
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onSave(text) }) {
                Text(stringResource(R.string.note_text_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.note_text_cancel)) }
        },
    )
}

/**
 * Issue 7 fix: shows a tapped note marker's actual stored text — previously tapping a marker
 * did nothing and there was no way to read a note back. Offers Edit (reopens [NoteTextDialog]
 * pre-filled) and Delete for that specific note.
 */
@Composable
private fun NoteViewDialog(marker: NoteMarker, onDismiss: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.note_text_title)) },
        text = { Text(marker.text) },
        confirmButton = {
            TextButton(onClick = onEdit) { Text(stringResource(R.string.note_view_edit)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text(stringResource(R.string.note_view_delete)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.note_text_cancel)) }
            }
        },
    )
}

/**
 * Asks where to insert a just-picked document's pages (PDF-006) — a 1-based position from
 * 1 to `pageCount + 1` inclusive (the latter means "after the last page", same range
 * [ReaderViewModel.insertDocumentAt] accepts).
 */
@Composable
private fun InsertPositionDialog(pageCount: Int, onDismiss: () -> Unit, onInsert: (targetPageNumber: Int) -> Unit) {
    var targetText by rememberSaveable { mutableStateOf((pageCount + 1).toString()) }
    val target = targetText.toIntOrNull()
    val targetIsValid = target != null && target in 1..(pageCount + 1)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.insert_position_title)) },
        text = {
            OutlinedTextField(
                value = targetText,
                onValueChange = { targetText = it.filter(Char::isDigit) },
                singleLine = true,
                label = { Text(stringResource(R.string.insert_position_label, pageCount + 1)) },
                isError = !targetIsValid,
            )
        },
        confirmButton = {
            TextButton(enabled = targetIsValid, onClick = { onInsert(target!!) }) {
                Text(stringResource(R.string.insert_position_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.insert_position_cancel)) }
        },
    )
}

/**
 * Lists every AcroForm field found in the document (PDF-009), one row per field, with a
 * widget matched to its actual type: a [androidx.compose.material3.Checkbox] for a
 * `PDCheckBox` ([PdfFormField.checkboxOnValue] non-null, toggling between it and "Off"), a
 * dropdown for a `PDChoice` ([PdfFormField.choiceOptions] non-empty), and — for everything
 * else, including a not-yet-special-cased radio-button group — the original free-text field
 * with an explicit Save button. The checkbox/dropdown widgets save immediately on change
 * (no separate Save step) since there's no free-text value to confirm first.
 */
@Composable
private fun FormFieldsDialog(
    fields: List<PdfFormField>,
    onDismiss: () -> Unit,
    onSave: (fullyQualifiedName: String, value: String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.form_fields_title)) },
        text = {
            LazyColumn {
                items(fields, key = { it.fullyQualifiedName }) { field ->
                    androidx.compose.foundation.layout.Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        Text(field.fullyQualifiedName, style = MaterialTheme.typography.labelMedium)
                        when {
                            field.checkboxOnValue != null -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    androidx.compose.material3.Checkbox(
                                        checked = field.value == field.checkboxOnValue,
                                        onCheckedChange = { checked ->
                                            onSave(field.fullyQualifiedName, if (checked) field.checkboxOnValue else "Off")
                                        },
                                    )
                                    Text(field.value.orEmpty())
                                }
                            }
                            field.choiceOptions.isNotEmpty() -> {
                                var expanded by remember(field.fullyQualifiedName) { mutableStateOf(false) }
                                Box {
                                    TextButton(onClick = { expanded = true }) {
                                        Text(field.value.orEmpty().ifBlank { stringResource(R.string.form_field_choice_placeholder) })
                                    }
                                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                        field.choiceOptions.forEach { option ->
                                            DropdownMenuItem(
                                                text = { Text(option) },
                                                onClick = {
                                                    expanded = false
                                                    onSave(field.fullyQualifiedName, option)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            else -> {
                                var text by rememberSaveable(field.fullyQualifiedName) { mutableStateOf(field.value.orEmpty()) }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = text,
                                        onValueChange = { text = it },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        enabled = text != field.value.orEmpty(),
                                        onClick = { onSave(field.fullyQualifiedName, text) },
                                    ) {
                                        Text(stringResource(R.string.form_field_save))
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.form_fields_done)) }
        },
    )
}

/**
 * Lists embedded-file attachments found in the document (PDF-009), with an extract action
 * per item plus — when there's more than one — an "Extract all" action that writes every
 * attachment into a user-picked directory in one step (PDF-009 batch extraction).
 */
@Composable
private fun AttachmentsDialog(
    attachments: List<PdfAttachment>,
    onDismiss: () -> Unit,
    onExtract: (name: String) -> Unit,
    onExtractAll: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.attachments_title)) },
        text = {
            androidx.compose.foundation.layout.Column {
                if (attachments.size > 1) {
                    TextButton(onClick = onExtractAll) {
                        Text(stringResource(R.string.attachments_extract_all_action))
                    }
                }
                AttachmentsList(attachments, onExtract)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.attachments_done)) }
        },
    )
}

@Composable
private fun AttachmentsList(attachments: List<PdfAttachment>, onExtract: (name: String) -> Unit) {
    LazyColumn {
        items(attachments, key = { it.name }) { attachment ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
                    Text(attachment.name)
                    val sizeLabel = attachment.sizeBytes?.let { "$it bytes" } ?: "—"
                    Text(sizeLabel, style = MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick = { onExtract(attachment.name) }) {
                    Text(stringResource(R.string.attachment_extract_action))
                }
            }
            HorizontalDivider()
        }
    }
}

/** PDF-003: a query field plus a tappable list of matches, each jumping to its page on tap. */
@Composable
private fun SearchDialog(
    results: List<PdfSearchMatch>,
    onQueryChanged: (String) -> Unit,
    onResultSelected: (pageIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.search_title)) },
        text = {
            androidx.compose.foundation.layout.Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        onQueryChanged(it)
                    },
                    singleLine = true,
                    label = { Text(stringResource(R.string.search_label)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (query.isNotBlank() && results.isEmpty()) {
                    Text(stringResource(R.string.search_no_results), style = MaterialTheme.typography.labelMedium)
                }
                LazyColumn {
                    items(results) { match ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onResultSelected(match.pageIndex) }
                                .padding(vertical = 8.dp),
                        ) {
                            androidx.compose.foundation.layout.Column {
                                Text(
                                    stringResource(R.string.search_result_page, match.pageIndex + 1),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Text(match.snippet, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.search_done)) }
        },
    )
}

/** PDF-002/PDF-004: the document's bookmark tree, indented by depth, tappable to jump to a page. */
@Composable
private fun OutlineDialog(
    outline: List<PdfOutlineItem>,
    onItemSelected: (pageIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.outline_title)) },
        text = {
            LazyColumn {
                items(outline) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (item.depth * 16).dp, top = 8.dp, bottom = 8.dp)
                            .then(
                                if (item.pageIndex != null) {
                                    Modifier.clickable { onItemSelected(item.pageIndex) }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        Text(item.title)
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.outline_done)) }
        },
    )
}

@Composable
private fun DocumentPropertiesDialog(state: ReaderUiState.Loaded, onDismiss: () -> Unit) {
    val metadata = state.documentMetadata
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.reader_properties_dismiss)) }
        },
        title = { Text(stringResource(R.string.reader_properties_title)) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(stringResource(R.string.reader_properties_name, metadata?.displayName ?: "—"))
                Text(stringResource(R.string.reader_properties_pages, state.pageCount))
                val sizeLabel = metadata?.sizeBytes?.let { "$it" } ?: "—"
                Text(stringResource(R.string.reader_properties_size, sizeLabel))
            }
        },
    )
}

/**
 * Production first-launch/empty Home state (Issue 1/3 of the Play Store readiness pass):
 * shown instead of silently auto-opening the bundled smoke-test fixture when there's no
 * document to restore. Offers the same "Open PDF" action as the toolbar, plus the user's
 * real recent documents (if any) so returning to a previously opened file doesn't require
 * reaching for the file picker again.
 */
@Composable
private fun HomeEmptyState(
    recentDocuments: List<RecentDocumentEntity>,
    onOpenDocumentClick: () -> Unit,
    onDocumentSelected: (String) -> Unit,
) {
    androidx.compose.foundation.layout.Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.reader_empty_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = stringResource(R.string.reader_empty_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
            )
            Button(onClick = onOpenDocumentClick) {
                Text(stringResource(R.string.reader_empty_open_action))
            }
        }
        if (recentDocuments.isNotEmpty()) {
            androidx.compose.foundation.layout.Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.reader_empty_recent_heading),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(recentDocuments) { recent ->
                        Text(
                            text = recent.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onDocumentSelected(recent.uri) }
                                .padding(vertical = 12.dp),
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/** Dropdown of recently opened documents (PDF-004): tap to reopen, or clear the whole list. */
@Composable
private fun RecentDocumentsMenu(
    expanded: Boolean,
    recentDocuments: List<RecentDocumentEntity>,
    onDismiss: () -> Unit,
    onDocumentSelected: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (recentDocuments.isEmpty()) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.reader_recent_empty)) },
                onClick = onDismiss,
                enabled = false,
            )
        } else {
            recentDocuments.forEach { recent ->
                DropdownMenuItem(
                    text = { Text(recent.displayName) },
                    onClick = { onDocumentSelected(recent.uri) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.reader_recent_clear)) },
                onClick = onClearHistory,
            )
        }
    }
}

/**
 * PDF-011/DEC-003: signed-out shows a single "Sign in with Google" item; signed-in shows the
 * account's email/name (disabled, display-only) and a "Sign out" item. Deliberately minimal —
 * no sync-status list or per-document upload UI here yet (tracked separately,
 * `planning/IMPLEMENTATION_BACKLOG.md` PDF-011 item 4); this menu only proves the real
 * sign-in/sign-out round trip against the real Firebase project.
 */
@Composable
private fun AccountMenu(
    expanded: Boolean,
    cloudUser: com.pdfreader.app.cloud.CloudUser?,
    onDismiss: () -> Unit,
    onSignInClick: () -> Unit,
    onSignOutClick: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (cloudUser == null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.reader_account_sign_in)) },
                onClick = onSignInClick,
            )
        } else {
            DropdownMenuItem(
                text = { Text(cloudUser.email ?: cloudUser.displayName ?: cloudUser.uid) },
                onClick = onDismiss,
                enabled = false,
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.reader_account_sign_out)) },
                onClick = onSignOutClick,
            )
        }
    }
}

/**
 * Pinch-to-zoom and pan on the current page (PDF-002). Zoom resets when the page or
 * [fitMode] changes. While [tapModeActive] is true (annotate mode, PDF-005, or
 * signature-placement mode, PDF-007), zoom/pan is disabled in favor of tap-to-place
 * ([onTap], called with normalized 0f..1f coordinates) — kept as distinct modes rather than
 * trying to reconcile a tap gesture with a simultaneous pinch/pan gesture. [fitMode] controls
 * the base (pre-pinch) size via [Image]'s own `contentScale`, so it adapts to the actual
 * container size rather than relying on the render width coincidentally matching the screen.
 * [showAnnotationMarkers] gates only the note-marker overlay (matching the existing
 * annotate-mode-only visibility); placed signature stamps are always shown when present,
 * since — unlike a transient marker — they represent a staged edit the user would otherwise
 * think had vanished when leaving placement mode.
 */
@Composable
private fun ZoomablePdfPage(
    state: ReaderUiState.Loaded,
    fitMode: PageFitMode,
    isLandscape: Boolean,
    tapModeActive: Boolean,
    showAnnotationMarkers: Boolean,
    onTap: (xFraction: Float, yFraction: Float) -> Unit,
    onSwipeNext: () -> Unit = {},
    onSwipePrevious: () -> Unit = {},
    onViewportWidthChanged: (Int) -> Unit = {},
) {
    var scale by rememberSaveable(state.pageIndex, fitMode) { mutableStateOf(MIN_ZOOM_SCALE) }
    var offsetX by rememberSaveable(state.pageIndex, fitMode) { mutableStateOf(0f) }
    var offsetY by rememberSaveable(state.pageIndex, fitMode) { mutableStateOf(0f) }
    // Confirmed via on-device measurement: the Box below renders its content centered
    // (vertically) regardless of contentAlignment once the child overflows via
    // requiredSize() + graphicsLayer — so "top align" has to be done by biasing offsetY's
    // resting position to the centered range's top extreme (+overflow/2) rather than by
    // relying on Alignment.TopCenter, which does not take effect here. This flag makes that
    // bias a one-time snap per page/fit-mode instead of fighting the user's own pan on every
    // minor layout fluctuation (e.g. the ad banner's height settling).
    var hasSnappedToTopInLandscape by rememberSaveable(state.pageIndex, fitMode) { mutableStateOf(false) }
    var layoutSize by remember { mutableStateOf(IntSize.Zero) }
    // Issue 8 fix: page-to-page swipe. At MIN_ZOOM_SCALE the pan below is clamped to 0 (the
    // whole page already fits), so a horizontal drag otherwise does nothing visible — this
    // tracks that same drag's raw horizontal distance so it can be turned into a page turn
    // once the gesture ends, without fighting the pinch/pan detector for the touch.
    var pendingSwipeX by remember(state.pageIndex) { mutableStateOf(0f) }

    // The displayed page rect within the container, honouring `fitMode`'s contentScale —
    // needed so annotation markers/signature stamps/taps (all normalized 0f..1f against the
    // *page*, not the container) land correctly even when PAGE fit mode letterboxes the page
    // inside a container of a different aspect ratio.
    val bitmapWidth = state.pageBitmap.width.toFloat()
    val bitmapHeight = state.pageBitmap.height.toFloat()
    val displayScale = if (layoutSize.width > 0 && layoutSize.height > 0 && bitmapWidth > 0 && bitmapHeight > 0) {
        val widthScale = layoutSize.width / bitmapWidth
        if (fitMode == PageFitMode.PAGE) minOf(widthScale, layoutSize.height / bitmapHeight) else widthScale
    } else {
        0f
    }
    val displayWidth = bitmapWidth * displayScale
    val displayHeight = bitmapHeight * displayScale
    // Issue 12 fix: Fit Width in landscape (Issue 10) often leaves the page taller than the
    // now-short viewport. Centering it (the non-landscape default) would start the user in the
    // middle of the page; top-aligning instead starts them at the top with the rest reachable
    // by panning down. Only meaningful for Fit Width — Fit Page never overflows the viewport.
    //
    // Confirmed via on-device pixel measurement: the Box below always renders its content
    // vertically centered once the child overflows via requiredSize() + graphicsLayer, no
    // matter what contentAlignment is set to (Alignment.TopCenter has no visible effect here).
    // So displayOffsetY/verticalOffsetRange always use the centered formula — top-alignment is
    // achieved below by biasing offsetY's *resting* position to this range's top extreme
    // (+overflow/2) rather than by trying to change where the Box places the child.
    val topAlignInLandscape = isLandscape && fitMode == PageFitMode.WIDTH
    val displayOffsetX = (layoutSize.width - displayWidth) / 2f
    val displayOffsetY = (layoutSize.height - displayHeight) / 2f

    // Issue 5 fix: without this, the page can be dragged arbitrarily far off-screen even when
    // it's already fully visible (scale == MIN_ZOOM_SCALE) since nothing previously clamped
    // offsetX/offsetY. Pan is now bounded to how far the *scaled* content actually extends
    // past the viewport on each axis — zero bound (no movement) once the whole page fits.
    fun verticalOffsetRange(scaleFactor: Float): ClosedFloatingPointRange<Float> {
        val overflow = maxOf(0f, displayHeight * scaleFactor - layoutSize.height)
        return -(overflow / 2f)..(overflow / 2f)
    }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val newScale = (scale * zoomChange).coerceIn(MIN_ZOOM_SCALE, MAX_ZOOM_SCALE)
        scale = newScale
        val maxOffsetX = maxOf(0f, (displayWidth * newScale - layoutSize.width) / 2f)
        val verticalRange = verticalOffsetRange(newScale)
        offsetX = (offsetX + panChange.x).coerceIn(-maxOffsetX, maxOffsetX)
        offsetY = (offsetY + panChange.y).coerceIn(verticalRange.start, verticalRange.endInclusive)
        // Only treat the drag as a swipe-to-turn-page candidate while the page is unzoomed
        // and the pan is actually clamped away (maxOffsetX == 0f) — once the user has zoomed
        // in enough to really pan, the same drag should keep panning instead.
        pendingSwipeX = if (maxOffsetX == 0f) pendingSwipeX + panChange.x else 0f
    }

    // Issue 9 fix: offsetX/offsetY were only ever re-clamped inside the pan callback above,
    // which never runs on its own when the container size changes (e.g. a screen rotation).
    // A pan recorded against the old (e.g. portrait) layoutSize could then land outside the
    // new layoutSize's bounds, rendering the page visibly shifted with part of its text
    // pushed off-screen until the user happened to pan again. Re-clamping whenever the
    // layout size (or scale) changes keeps the page fully in view right after rotation.
    LaunchedEffect(state.pageIndex, layoutSize, scale, displayWidth, displayHeight, isLandscape) {
        val maxOffsetX = maxOf(0f, (displayWidth * scale - layoutSize.width) / 2f)
        val verticalRange = verticalOffsetRange(scale)
        offsetX = offsetX.coerceIn(-maxOffsetX, maxOffsetX)
        if (topAlignInLandscape && !hasSnappedToTopInLandscape && verticalRange.endInclusive > 0f) {
            // One-time snap (per page/fit-mode) to this range's top extreme, instead of the
            // true midpoint (0f) a plain clamp would leave it at — see the measurement note
            // above displayOffsetY/verticalOffsetRange. Gated on hasSnappedToTopInLandscape so
            // a later layout fluctuation (ad banner height settling, bitmap quality upgrade)
            // re-clamps the user's own pan instead of yanking them back to the top again.
            offsetY = verticalRange.endInclusive
            hasSnappedToTopInLandscape = true
        } else {
            offsetY = offsetY.coerceIn(verticalRange.start, verticalRange.endInclusive)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged {
                layoutSize = it
                onViewportWidthChanged(it.width)
            }
            .clipToBounds(),
        contentAlignment = if (topAlignInLandscape) Alignment.TopCenter else Alignment.Center,
    ) {
        // Issue 12 fix (continued): Image used to be forced to fillMaxSize(), so at scale 1
        // (no pinch-zoom) its own ContentScale/alignment cropped away everything beyond the
        // viewport *before* the pan transform below ever ran — translationY then just slid
        // that already-cropped, viewport-sized layer around, revealing blank space instead of
        // more of the page. Sizing it to its true scaled dimensions instead (clipped by the
        // Box above) makes the overflow actually exist to pan into.
        val imageDensity = LocalDensity.current
        // Root cause (confirmed via on-device PdfMeasure logging): Modifier.size() clamps its
        // request down to whatever max constraints the parent Box hands it — in landscape that
        // Box is shorter than displayHeight (the page overflows), so the Image was silently
        // shrunk to the Box's own height and then ContentScale.FillBounds stretched the bitmap
        // to fill that undersized box, visibly squishing every page vertically. requiredSize()
        // ignores incoming constraints and forces the Image to really measure at
        // displayWidth x displayHeight, so it can genuinely overflow the Box — clipToBounds()
        // on the outer Box then clips the *drawn* pixels to the viewport, and the pan transform
        // below can translate through the real overflow instead of an already-squished image.
        val naturalSize = if (displayWidth > 0 && displayHeight > 0) {
            Modifier.requiredSize(with(imageDensity) { displayWidth.toDp() }, with(imageDensity) { displayHeight.toDp() })
        } else {
            Modifier.fillMaxSize()
        }
        // Root cause of the "tapping a marker creates a duplicate instead of opening it" bug
        // (confirmed on-device by logging the tap's computed fraction against the stored
        // marker's fraction): detectTapGestures below is attached to the Image's own
        // modifier chain, so the `offset` it reports is already local to the Image — i.e.
        // already relative to the page content, with the Box's centering/letterboxing
        // offset baked out by the pointer-dispatch itself. Subtracting displayOffsetX/Y
        // again (as if `offset` were still in the Box's coordinate space) double-counts
        // that offset, shifting every tap's computed fraction by -displayOffsetY/displayHeight
        // vertically (displayOffsetX is near-zero for a width-filling page, which is why
        // only the vertical placement of new markers/hits looked wrong). The marker Canvas
        // below, by contrast, correctly adds displayOffsetY back on when drawing, since
        // *its* `matchParentSize()` coordinate space is the Box's, not the Image's — so
        // taps and drawn positions were never using the same frame to begin with.
        // rememberUpdatedState also keeps this reading the current onTap/annotationMarkers
        // without having to restart (and drop) the gesture-detection coroutine.
        val currentTapHandler by rememberUpdatedState { offset: Offset ->
            if (displayWidth > 0 && displayHeight > 0) {
                val xFraction = (offset.x / displayWidth).coerceIn(0f, 1f)
                val yFraction = (offset.y / displayHeight).coerceIn(0f, 1f)
                onTap(xFraction, yFraction)
            }
        }
        val imageModifier = naturalSize
            .let { base ->
                if (tapModeActive) {
                    base.pointerInput(state.pageIndex, fitMode, layoutSize) {
                        detectTapGestures { offset -> currentTapHandler(offset) }
                    }
                } else {
                    base
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY,
                        )
                        .transformable(state = transformState)
                        // Watches (without consuming) for the gesture to end, then turns an
                        // accumulated horizontal swipe into a page change. Runs in the Final
                        // pass so it never competes with transformable's own consumption.
                        .pointerInput(state.pageIndex, layoutSize) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                                do {
                                    val event = awaitPointerEvent(pass = PointerEventPass.Final)
                                } while (event.changes.any { it.pressed })
                                val threshold = layoutSize.width * SWIPE_THRESHOLD_FRACTION
                                if (threshold > 0f && kotlin.math.abs(pendingSwipeX) > threshold) {
                                    if (pendingSwipeX < 0f) onSwipeNext() else onSwipePrevious()
                                }
                                pendingSwipeX = 0f
                            }
                        }
                }
            }
            .rotate(state.pageRotationDegrees.toFloat())

        Image(
            bitmap = remember(state.pageBitmap) { state.pageBitmap.asImageBitmap() },
            contentDescription = stringResource(R.string.reader_page_label, state.pageIndex + 1, state.pageCount),
            // Fit (not FillBounds): naturalSize above already measures the Image at exactly
            // displayWidth x displayHeight, which is derived from the bitmap's own aspect
            // ratio — so this never has to stretch anything. Using Fit instead of FillBounds
            // is a defensive guarantee against stretching from float->dp rounding rather than
            // a behavior change.
            contentScale = ContentScale.Fit,
            modifier = imageModifier,
        )

        if (showAnnotationMarkers && displayWidth > 0) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val radiusPx = MARKER_RADIUS_DP * density
                state.annotationMarkers.forEach { (xFraction, yFraction) ->
                    drawCircle(
                        color = Color.Red,
                        radius = radiusPx,
                        center = Offset(displayOffsetX + xFraction * displayWidth, displayOffsetY + yFraction * displayHeight),
                    )
                }
            }
        }

        if (state.signatureStamps.isNotEmpty() && displayWidth > 0) {
            Canvas(modifier = Modifier.matchParentSize()) {
                state.signatureStamps.forEach { stamp ->
                    val widthPx = stamp.widthFraction * displayWidth
                    val heightPx = widthPx * stamp.bitmap.height / stamp.bitmap.width.toFloat()
                    drawImage(
                        image = stamp.bitmap.asImageBitmap(),
                        dstOffset = IntOffset(
                            (displayOffsetX + stamp.xFraction * displayWidth).toInt(),
                            (displayOffsetY + stamp.yFraction * displayHeight).toInt(),
                        ),
                        dstSize = IntSize(widthPx.toInt().coerceAtLeast(1), heightPx.toInt().coerceAtLeast(1)),
                    )
                }
            }
        }

        if (state.highlightMarkers.isNotEmpty() && displayWidth > 0) {
            Canvas(modifier = Modifier.matchParentSize()) {
                state.highlightMarkers.forEach { highlight ->
                    drawRect(
                        color = Color.Yellow.copy(alpha = 0.4f),
                        topLeft = Offset(
                            displayOffsetX + highlight.xFraction * displayWidth,
                            displayOffsetY + highlight.yFraction * displayHeight,
                        ),
                        size = androidx.compose.ui.geometry.Size(
                            highlight.widthFraction * displayWidth,
                            highlight.heightFraction * displayHeight,
                        ),
                    )
                }
            }
        }
    }
}

/**
 * Continuous-scroll layout (PDF-002): every page rendered on demand as it scrolls into
 * view, via [ReaderViewModel.pageBitmap] (which caches per page index so re-entering the
 * same page doesn't re-render). Pinch-zoom is not supported in this mode — switch to
 * single-page mode to zoom (tracked as a backlog follow-up).
 */
@Composable
private fun ContinuousPdfPages(pageCount: Int, viewModel: ReaderViewModel) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(pageCount) { index ->
            var bitmap by remember(index) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(index) {
                bitmap = viewModel.pageBitmap(index, ReaderViewModel.FULL_PAGE_WIDTH)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                val pageBitmap = bitmap
                if (pageBitmap != null) {
                    Image(
                        bitmap = remember(pageBitmap) { pageBitmap.asImageBitmap() },
                        contentDescription = stringResource(R.string.reader_page_label, index + 1, pageCount),
                    )
                } else {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

/** Horizontal strip of page thumbnails; tapping one jumps there (PDF-002). */
@Composable
private fun ThumbnailStrip(
    pageCount: Int,
    currentPageIndex: Int,
    viewModel: ReaderViewModel,
    onPageSelected: (Int) -> Unit,
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        items(pageCount) { index ->
            var thumbnail by remember(index) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(index) {
                thumbnail = viewModel.pageBitmap(index, ReaderViewModel.THUMBNAIL_WIDTH)
            }
            val isCurrent = index == currentPageIndex
            val pageLabel = stringResource(R.string.reader_page_label, index + 1, pageCount)
            Box(
                modifier = Modifier
                    .padding(4.dp)
                    .border(
                        width = if (isCurrent) 2.dp else 0.dp,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.Transparent,
                    )
                    .clickable(onClickLabel = pageLabel) { onPageSelected(index) }
                    .size(width = 64.dp, height = 88.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = pageLabel
                        selected = isCurrent
                    },
                contentAlignment = Alignment.Center,
            ) {
                val pageThumbnail = thumbnail
                if (pageThumbnail != null) {
                    Image(
                        bitmap = remember(pageThumbnail) { pageThumbnail.asImageBitmap() },
                        contentDescription = null,
                        modifier = Modifier.height(80.dp),
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** Menu for creating/selecting/deleting saved visual signatures (PDF-007). */
@Composable
private fun SignatureMenu(
    expanded: Boolean,
    savedSignatures: List<SavedSignature>,
    onDismiss: () -> Unit,
    onDrawNew: () -> Unit,
    onTypeNew: () -> Unit,
    onImportNew: () -> Unit,
    onSelect: (id: String) -> Unit,
    onDelete: (id: String) -> Unit,
) {
    val deleteSignatureDescription = stringResource(R.string.reader_signature_menu_delete_description)
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        // docs/SECURITY_PRIVACY.md §5: "Clearly label visual signatures as appearances only."
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(R.string.reader_signature_disclaimer),
                    style = MaterialTheme.typography.labelSmall,
                )
            },
            onClick = {},
            enabled = false,
        )
        HorizontalDivider()
        DropdownMenuItem(text = { Text(stringResource(R.string.reader_signature_menu_draw)) }, onClick = onDrawNew)
        DropdownMenuItem(text = { Text(stringResource(R.string.reader_signature_menu_type)) }, onClick = onTypeNew)
        DropdownMenuItem(text = { Text(stringResource(R.string.reader_signature_menu_import)) }, onClick = onImportNew)
        if (savedSignatures.isNotEmpty()) {
            HorizontalDivider()
            savedSignatures.forEach { signature ->
                DropdownMenuItem(
                    text = {
                        Row {
                            Image(
                                bitmap = remember(signature.id) { signature.bitmap.asImageBitmap() },
                                contentDescription = null,
                                modifier = Modifier.height(24.dp),
                            )
                            Text(" " + stringResource(R.string.reader_signature_menu_place))
                        }
                    },
                    onClick = { onSelect(signature.id) },
                    trailingIcon = {
                        TextButton(
                            onClick = { onDelete(signature.id) },
                            modifier = Modifier.clearAndSetSemantics {
                                contentDescription = deleteSignatureDescription
                            },
                        ) {
                            Text(stringResource(R.string.reader_signature_menu_delete))
                        }
                    },
                )
            }
        }
    }
}

/**
 * Menu for certificate-based digital signing (PDF-008, DEC-002): create/select a device-bound
 * Keystore identity, or sign with an imported PKCS#12 certificate. Deliberately a separate
 * menu/button from [SignatureMenu] (visual signatures, PDF-007) — the two are different
 * things (an image stamp vs. a cryptographic signature) and this project's security doc
 * requires not conflating them in the UI.
 */
@Composable
private fun DigitalSignMenu(
    expanded: Boolean,
    signingIdentities: List<SigningIdentity>,
    onDismiss: () -> Unit,
    onCreateNewIdentity: () -> Unit,
    onSignWithIdentity: (alias: String) -> Unit,
    onDeleteIdentity: (alias: String) -> Unit,
    onImportPkcs12: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        // DEC-002 (docs/DECISIONS_AND_OPEN_QUESTIONS.md): this app does not check certificate
        // revocation or offer long-term validation in this version — disclosed here.
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(R.string.reader_digital_sign_menu_disclaimer),
                    style = MaterialTheme.typography.labelSmall,
                )
            },
            onClick = {},
            enabled = false,
        )
        HorizontalDivider()
        DropdownMenuItem(text = { Text(stringResource(R.string.reader_digital_sign_menu_new_identity)) }, onClick = onCreateNewIdentity)
        DropdownMenuItem(text = { Text(stringResource(R.string.reader_digital_sign_menu_import_pkcs12)) }, onClick = onImportPkcs12)
        if (signingIdentities.isNotEmpty()) {
            HorizontalDivider()
            signingIdentities.forEach { identity ->
                val deleteIdentityDescription = stringResource(
                    R.string.reader_digital_sign_menu_delete_identity_description,
                    identity.displayName,
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.reader_digital_sign_menu_use_identity, identity.displayName)) },
                    onClick = { onSignWithIdentity(identity.alias) },
                    trailingIcon = {
                        TextButton(
                            onClick = { onDeleteIdentity(identity.alias) },
                            modifier = Modifier.clearAndSetSemantics {
                                contentDescription = deleteIdentityDescription
                            },
                        ) {
                            Text(stringResource(R.string.reader_digital_sign_menu_delete_identity))
                        }
                    },
                )
            }
        }
    }
}

/**
 * Shows the result of verifying every digital signature already in the opened document
 * (PDF-008's "validate" half, [ReaderUiState.Loaded.signatureVerifications]). Carries the
 * same DEC-002-required disclosure as [DigitalSignMenu] — this only reports cryptographic
 * self-consistency, never "trusted."
 */
@Composable
private fun SignatureVerificationDialog(results: List<SignatureVerificationResult>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.digital_sign_verify_title)) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(
                    stringResource(R.string.digital_sign_verify_disclaimer),
                    style = MaterialTheme.typography.labelSmall,
                )
                results.forEach { result ->
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text(
                        stringResource(R.string.digital_sign_verify_signer, result.signerName ?: "—"),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = if (result.cryptographicallyValid) {
                            stringResource(R.string.digital_sign_verify_valid)
                        } else {
                            stringResource(R.string.digital_sign_verify_invalid)
                        },
                        color = if (result.cryptographicallyValid) Color.Unspecified else MaterialTheme.colorScheme.error,
                    )
                    Text(
                        if (result.certificateCurrentlyValid) {
                            stringResource(R.string.digital_sign_verify_cert_valid)
                        } else {
                            stringResource(R.string.digital_sign_verify_cert_invalid)
                        },
                    )
                    if (!result.coversEntireDocument) {
                        Text(stringResource(R.string.digital_sign_verify_partial_coverage))
                    }
                    when (result.chainValid) {
                        true -> Text(stringResource(R.string.digital_sign_verify_chain_valid))
                        false -> Text(
                            stringResource(R.string.digital_sign_verify_chain_invalid),
                            color = MaterialTheme.colorScheme.error,
                        )
                        null -> Unit
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.digital_sign_verify_dismiss)) }
        },
    )
}

@Composable
private fun CreateSigningIdentityDialog(onDismiss: () -> Unit, onCreate: (displayName: String) -> Unit) {
    var displayName by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.digital_sign_create_identity_title)) },
        text = {
            androidx.compose.foundation.layout.Column {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.digital_sign_create_identity_placeholder)) },
                )
                Text(
                    stringResource(R.string.digital_sign_create_identity_disclaimer),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = displayName.isNotBlank(), onClick = { onCreate(displayName) }) {
                Text(stringResource(R.string.digital_sign_create_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.signature_cancel)) }
        },
    )
}

/**
 * Prompts for the password of a document that failed to open with
 * [com.pdfreader.app.model.PdfOpenError.PasswordProtected] (PDF-013). [errorMessage] is
 * null for the first prompt and set to a specific message once a previously submitted
 * password turned out to be wrong, so the user isn't just shown the same blank field twice
 * with no feedback.
 */
@Composable
private fun PasswordPromptDialog(errorMessage: String?, onDismiss: () -> Unit, onSubmit: (password: String) -> Unit) {
    // Deliberately `remember`, not `rememberSaveable` (docs/SECURITY_PRIVACY.md §2 — never
    // persist a password): `rememberSaveable` would serialize the typed-so-far plaintext into
    // the saved-instance-state Bundle, surviving a config change or process-death restore.
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.password_prompt_title)) },
        text = {
            androidx.compose.foundation.layout.Column {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    label = { Text(stringResource(R.string.password_prompt_label)) },
                    isError = errorMessage != null,
                )
                if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = password.isNotEmpty(), onClick = { onSubmit(password) }) {
                Text(stringResource(R.string.password_prompt_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.password_prompt_cancel)) }
        },
    )
}

@Composable
private fun Pkcs12PasswordDialog(onDismiss: () -> Unit, onSubmit: (password: CharArray) -> Unit) {
    // Deliberately `remember`, not `rememberSaveable` — see the same note on
    // [PasswordPromptDialog] above.
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.digital_sign_pkcs12_password_title)) },
        text = {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                placeholder = { Text(stringResource(R.string.digital_sign_pkcs12_password_placeholder)) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(password.toCharArray()) }) {
                Text(stringResource(R.string.digital_sign_pkcs12_sign_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.signature_cancel)) }
        },
    )
}

/** Draw-a-signature dialog (PDF-007): finger-drawn strokes, rendered to a transparent-background bitmap on save. */
@Composable
private fun DrawSignatureDialog(onDismiss: () -> Unit, onSave: (Bitmap) -> Unit) {
    val strokes = remember { mutableStateListOf<MutableList<Offset>>() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.signature_draw_title)) },
        text = {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline)
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { offset -> strokes.add(mutableStateListOf(offset)) },
                            onDrag = { change, _ -> strokes.lastOrNull()?.add(change.position) },
                        )
                    },
            ) {
                strokes.forEach { points ->
                    for (i in 1 until points.size) {
                        drawLine(color = Color.Black, start = points[i - 1], end = points[i], strokeWidth = 6f)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = strokes.isNotEmpty(),
                onClick = { renderStrokesToBitmap(strokes, canvasSize)?.let(onSave) },
            ) {
                Text(stringResource(R.string.signature_save))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { strokes.clear() }) { Text(stringResource(R.string.signature_clear)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.signature_cancel)) }
            }
        },
    )
}

private fun renderStrokesToBitmap(strokes: List<List<Offset>>, size: IntSize): Bitmap? {
    if (size.width <= 0 || size.height <= 0) return null
    val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = android.graphics.Paint().apply {
        color = android.graphics.Color.BLACK
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 6f
        isAntiAlias = true
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
    }
    strokes.forEach { points ->
        for (i in 1 until points.size) {
            canvas.drawLine(points[i - 1].x, points[i - 1].y, points[i].x, points[i].y, paint)
        }
    }
    return bitmap
}

/** Type-a-signature dialog (PDF-007): rendered to a transparent-background bitmap on save. */
@Composable
private fun TypeSignatureDialog(onDismiss: () -> Unit, onSave: (Bitmap) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.signature_type_title)) },
        text = {
            androidx.compose.foundation.layout.Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.signature_type_placeholder)) },
                )
                if (text.isNotBlank()) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = FontFamily.Cursive,
                            fontStyle = FontStyle.Italic,
                        ),
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onSave(renderTextToBitmap(text)) }) {
                Text(stringResource(R.string.signature_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.signature_cancel)) }
        },
    )
}

private fun renderTextToBitmap(text: String): Bitmap {
    val paint = android.graphics.Paint().apply {
        color = android.graphics.Color.BLACK
        textSize = 72f
        isAntiAlias = true
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.ITALIC)
    }
    val bounds = android.graphics.Rect()
    paint.getTextBounds(text, 0, text.length, bounds)
    val padding = 24
    val width = (bounds.width() + padding * 2).coerceAtLeast(1)
    val height = (bounds.height() + padding * 2).coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawText(text, (padding - bounds.left).toFloat(), (padding - bounds.top).toFloat(), paint)
    return bitmap
}

@Composable
private fun PageNavigationBar(onPrevious: () -> Unit, onNext: () -> Unit, compact: Boolean = false) {
    // Landscape has far less spare screen height than portrait (see the PdfMeasure
    // investigation — chrome around the page was eating well over half of a 1080px-tall
    // landscape viewport), so this trims its own padding there to give the page a little
    // more room without removing or resizing the buttons themselves.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(if (compact) 2.dp else 8.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        ToolbarTextButton(
            label = stringResource(R.string.reader_previous_page),
            onClick = onPrevious,
        )
        ToolbarTextButton(
            label = stringResource(R.string.reader_next_page),
            onClick = onNext,
        )
    }
}
