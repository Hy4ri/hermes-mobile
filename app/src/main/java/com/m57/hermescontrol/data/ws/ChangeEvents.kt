package com.m57.hermescontrol.data.ws

/**
 * Change-event vocabulary for [WsEvent.ChangeEvent].
 *
 * The gateway advertises `change_events: true` in the `gateway.ready`
 * handshake and broadcasts these when its on-disk signatures move
 * (`tui_gateway/server.py` `_CHANGE_WATCHES`), so clients can demote
 * blind polling to a slow backstop. Backends without the feature never
 * broadcast — consumers simply stay quiet.
 *
 */
object ChangeEvents {
    const val CRON = "cron.changed"
    const val SESSIONS = "sessions.changed"
    const val PLATFORMS = "platforms.changed"
    const val PAIRING = "pairing.changed"
    const val PROJECTS = "projects.changed"
    const val PET = "pet.changed"
    const val MODEL_CATALOG = "model_catalog.changed"
}
