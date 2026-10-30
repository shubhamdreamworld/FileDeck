package com.biofield.filemanager.ui.nav

import kotlinx.serialization.Serializable

@Serializable object OnboardingRoute
@Serializable object HomeRoute
@Serializable data class BrowseRoute(val path: String? = null)
@Serializable object SearchRoute
@Serializable object StorageRoute
@Serializable data class CategoryRoute(val category: String)
@Serializable object LargeFilesRoute
@Serializable object DuplicatesRoute
@Serializable object EmptyFoldersRoute
@Serializable object TrashRoute
@Serializable object OperationsRoute
@Serializable object SettingsRoute
@Serializable data class ImageViewerRoute(val path: String)
@Serializable data class TextViewerRoute(val path: String)
@Serializable data class ArchiveRoute(val path: String)

/** Category identifiers used by Home and the Category screen. */
enum class HomeCategory { RECENTS, DOWNLOADS, IMAGES, VIDEOS, AUDIO, DOCUMENTS, ARCHIVES, LARGE, BROWSE }
