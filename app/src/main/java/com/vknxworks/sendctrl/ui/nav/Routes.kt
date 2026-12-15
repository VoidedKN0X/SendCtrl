package com.vknxworks.sendctrl.ui.nav

import kotlinx.serialization.Serializable

// Tabs
@Serializable data object ReceiveRoute
@Serializable data object SendRoute

// Opened from the profile picture: the You page, and Settings from there
@Serializable data object YouRoute
@Serializable data object SettingsRoute

// Pushed screens
@Serializable data object HistoryRoute
@Serializable data object FavoritesRoute
@Serializable data object SelectionRoute
@Serializable data object WebShareRoute

/** An incoming request waiting for Accept or Decline. */
@Serializable data class RequestRoute(val session: String)

/** A transfer's progress, either way. */
@Serializable data class TransferRoute(val id: String)

/** A message that arrived (or one from the history). */
@Serializable data class MessageRoute(val id: String)
