package com.m57.hermescontrol.ui.chat

import android.content.res.Configuration
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.PhoneBotsScreen
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.HermesDatabase
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.theme.MessengerTheme
import com.m57.hermescontrol.ui.common.BotAvatar
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.LoadingState
import com.m57.hermescontrol.ui.profiles.AgentNameDialog
import com.m57.hermescontrol.ui.profiles.AgentSwitcherViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

internal data class BotSnippet(
    val text: String,
    val timeMillis: Long,
)

internal data class PhoneBot(
    val profile: ProfileInfo,
    val name: String,
    val snippet: BotSnippet? = null,
    val cat: Int = preferredCat(profile.name, 0),
)

internal fun ProfileInfo.botSnippet(local: BotSnippet? = null): BotSnippet? {
    fun summary(
        text: String?,
        seconds: Double?,
    ): BotSnippet? {
        val time = seconds?.takeIf { it.isFinite() && it > 0 }?.let { (it * 1000).toLong() } ?: 0L
        if (text.isNullOrBlank() && time == 0L) return null
        return BotSnippet(text.orEmpty().trim(), time)
    }
    val candidates =
        listOfNotNull(
            last_session?.let { summary(it.preview, it.last_active ?: it.started_at) },
            canonical_session?.let { summary(it.preview, it.last_active ?: it.started_at) },
            local,
        )
    val newest = candidates.maxByOrNull { it.timeMillis } ?: return null
    return if (newest.text.isNotBlank()) {
        newest
    } else {
        newest.copy(
            text =
                candidates
                    .filter { it.text.isNotBlank() }
                    .maxByOrNull { it.timeMillis }
                    ?.text
                    .orEmpty(),
        )
    }
}

internal class PhoneBotsState(
    val bots: List<PhoneBot>,
    val current: PhoneBot,
    val connection: String?,
    val busy: Boolean,
    val failed: Boolean,
    val error: String?,
    val switcher: AgentSwitcherViewModel,
)

@Composable
internal fun rememberPhoneBots(
    connected: Boolean,
    list: Boolean = false,
): PhoneBotsState {
    val scope by AuthManager.dataScopeFlow.collectAsStateWithLifecycle()
    val server = scope?.copy(activeProfileId = "")?.inMemoryKey()
    // Discard collected rows and Room snippets immediately when the authenticated gateway changes.
    return key(server) { rememberGatewayBots(scope, server, connected, list) }
}

@Composable
private fun rememberGatewayBots(
    scope: DataScope?,
    server: String?,
    connected: Boolean,
    list: Boolean,
): PhoneBotsState {
    val connection = scope?.connectionProfileId
    val active = scope?.activeProfileId ?: AuthManager.DEFAULT_PROFILE_ID
    val switcher: AgentSwitcherViewModel = viewModel(key = "phone-bots-$server")
    val profiles by switcher.agentProfiles.collectAsStateWithLifecycle()
    val busy by switcher.agentSwitchLoading.collectAsStateWithLifecycle()
    val creating by switcher.creating.collectAsStateWithLifecycle()
    val failed by switcher.loadFailed.collectAsStateWithLifecycle()
    val error by switcher.switchError.collectAsStateWithLifecycle()
    val variants by AgentDisplayName.mascots.collectAsStateWithLifecycle()
    val names by AgentDisplayName.names.collectAsStateWithLifecycle()
    LaunchedEffect(connected, server) {
        if (server != null && (list || (connected && profiles.isEmpty()))) switcher.loadAgents()
    }
    val context = LocalContext.current.applicationContext
    val cache by produceState(emptyMap<String, BotSnippet>(), server, profiles, busy) {
        if (!list || busy || profiles.isEmpty()) return@produceState
        val id = connection ?: return@produceState
        value =
            withContext(Dispatchers.IO) {
                try {
                    val dao = HermesDatabase.get(context).chatMessageDao()
                    profiles
                        .mapNotNull { profile ->
                            val session =
                                AuthManager.lastOpenedSessionForBot(id, profile.name) ?: return@mapNotNull null
                            val last =
                                dao.getLatestMessagePage(session, 16).firstOrNull {
                                    (it.role == "USER" || it.role == "ASSISTANT") && it.content.isNotBlank()
                                } ?: return@mapNotNull null
                            profile.name to BotSnippet(last.content.trim(), last.timestamp)
                        }.toMap()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A local history read must not prevent opening a gateway conversation.
                    emptyMap()
                }
            }
    }
    val bots =
        remember(profiles, names, connection, cache, variants) {
            val labels = profiles.associate { it.name to AgentDisplayName.resolve(connection, it.name, names) }
            val counts = labels.values.groupingBy { it.lowercase() }.eachCount()
            val cats =
                assignCats(
                    (profiles.map { it.name } + active).associateWith {
                        AgentDisplayName.mascotVariant(connection, it, variants)
                    },
                )
            profiles
                .distinctBy { it.name }
                .map {
                    val label = labels.getValue(it.name)
                    val display = if (counts.getValue(label.lowercase()) > 1) "$label (${it.name})" else label
                    PhoneBot(
                        it,
                        display,
                        it.botSnippet(cache[it.name]),
                        cats.getValue(it.name),
                    )
                }.sortedByDescending { it.snippet?.timeMillis ?: 0L }
        }
    val current =
        bots.find { it.profile.name == active }
            ?: PhoneBot(
                ProfileInfo(active),
                AgentDisplayName.resolve(connection, active, names),
                cat = preferredCat(active, AgentDisplayName.mascotVariant(connection, active, variants)),
            )
    return PhoneBotsState(bots, current, connection, busy || creating, failed, error, switcher)
}

@Composable
internal fun PhoneBotList() {
    val state = rememberPhoneBots(connected = true, list = true)
    val chat: ChatViewModel = viewModel()
    val chatState by chat.uiState.collectAsStateWithLifecycle()
    val switcher = state.switcher
    val opened by switcher.openedProfile.collectAsStateWithLifecycle()
    var creating by rememberSaveable(state.connection) { mutableStateOf(false) }
    var renaming by rememberSaveable(state.connection) { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val active = state.current.profile.name
    LaunchedEffect(opened, active) {
        if (opened != null && opened == active && NavigationController.backStack?.lastOrNull() == PhoneBotsScreen) {
            switcher.consumeOpenedProfile()
            creating = false
            NavigationController.navigateTo(com.m57.hermescontrol.ChatScreen)
        }
    }
    LaunchedEffect(state.error, creating) {
        if (!creating) {
            state.error?.let {
                snackbar.showSnackbar(it)
                switcher.clearSwitchError()
            }
        }
    }
    HermesScaffold(
        title = { Text(stringResource(R.string.phone_bots)) },
        drawerGesturesEnabled = false,
        showConnectionBanner = false,
        onRefresh = switcher::loadAgents,
        isRefreshing = state.busy && state.bots.isNotEmpty(),
        snackbarHost = { SnackbarHost(snackbar) },
        actions = {
            HermesIconButton(
                Icons.Outlined.Add,
                stringResource(R.string.phone_bot_new),
                onClick = { creating = true },
                enabled = !state.busy && state.connection != null,
                modifier = Modifier.testTag("phone_bot_new"),
            )
        },
    ) {
        when {
            state.busy && state.bots.isEmpty() -> {
                LoadingState()
            }

            state.failed -> {
                ErrorState(stringResource(R.string.phone_bot_load_failed), switcher::loadAgents)
            }

            state.bots.isEmpty() -> {
                EmptyState(
                    title = stringResource(R.string.phone_bots_empty),
                    actionLabel = stringResource(R.string.phone_bot_new),
                    onAction = { creating = true },
                )
            }

            else -> {
                BotContacts(
                    state.bots,
                    active,
                    state.busy,
                    onSelect = { profile ->
                        if (profile == active) {
                            NavigationController.navigateTo(com.m57.hermescontrol.ChatScreen)
                        } else {
                            switcher.onAgentSelected(profile)
                        }
                    },
                    onRename = { renaming = it },
                    activeState =
                        when {
                            !chatState.isConnected -> MascotState.Offline
                            chatState.isAgentTyping -> MascotState.Working
                            else -> MascotState.Still
                        },
                )
            }
        }
    }
    renaming?.let { AgentNameDialog(state.connection, it, onDismiss = { renaming = null }) }
    if (creating) {
        NewBotDialog(
            state.busy,
            state.error,
            { switcher.nextBotProfile(it, active) },
            state.bots.map { it.cat },
            switcher::createAgent,
        ) {
            switcher.clearSwitchError()
            creating = false
        }
    }
}

@Composable
internal fun BotPortrait(
    bot: PhoneBot,
    size: Dp,
    state: MascotState = MascotState.Still,
) {
    val avatar = remember(bot.profile) { bot.profile.displayAvatarMeta }
    if (avatar?.image_url.isNullOrBlank()) {
        PhoneMascot(bot.cat, bot.name, state, Modifier.size(size))
    } else {
        BotAvatar(
            name = bot.name,
            avatar = avatar,
            modifier = Modifier.alpha(if (state == MascotState.Offline) 0.42f else 1f),
            size = size,
            showPresence = false,
            contentDescription = bot.name,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BotContacts(
    bots: List<PhoneBot>,
    active: String,
    busy: Boolean,
    onSelect: (String) -> Unit,
    onRename: (String) -> Unit,
    activeState: MascotState = MascotState.Still,
) {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(DateUtils.MINUTE_IN_MILLIS)
            value = System.currentTimeMillis()
        }
    }
    val largeText = LocalDensity.current.fontScale > 1.3f
    val rename = stringResource(R.string.phone_bot_rename)
    LazyColumn(Modifier.fillMaxSize()) {
        items(bots, key = { it.profile.name }) { bot ->
            val profile = bot.profile.name
            val current = profile == active
            Row(
                Modifier
                    .fillMaxWidth()
                    .semantics { selected = current }
                    .combinedClickable(
                        enabled = !busy,
                        role = Role.Button,
                        onLongClickLabel = rename,
                        onLongClick = { onRename(profile) },
                    ) { onSelect(profile) }
                    .heightIn(min = 80.dp)
                    .padding(horizontal = 18.dp, vertical = 12.dp)
                    .testTag("phone_bot_$profile"),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BotPortrait(bot, 48.dp, if (current) activeState else MascotState.Still)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            bot.name,
                            Modifier.weight(1f).clearAndSetSemantics {},
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (current) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                        if (!largeText) BotTime(bot.snippet, now)
                    }
                    Text(
                        bot.snippet?.text?.takeIf { it.isNotBlank() } ?: stringResource(R.string.phone_bot_no_messages),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (largeText) BotTime(bot.snippet, now)
                }
            }
            HorizontalDivider(Modifier.padding(start = 80.dp), thickness = Dp.Hairline)
        }
    }
}

@Composable
private fun BotTime(
    snippet: BotSnippet?,
    now: Long,
) {
    val time = snippet?.timeMillis ?: return
    if (time <= 0) return
    val relative =
        DateUtils.getRelativeTimeSpanString(
            time.coerceAtMost(now),
            now,
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE,
        )
    Text(
        relative.toString(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun NewBotDialog(
    busy: Boolean,
    error: String?,
    profileFor: (String) -> String,
    taken: Collection<Int>,
    onCreate: (String, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var shuffles by rememberSaveable { mutableStateOf(0) }
    // The cat shown here is the one the bot keeps: a free one first, so no two bots share a cat.
    val (cat, variant) = newBotCat(profileFor(name.trim()), shuffles, taken)
    val submit: () -> Unit = { if (!busy && name.isNotBlank()) onCreate(name.trim(), variant) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.phone_bot_new)) },
        text = {
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PhoneMascot(
                        cat,
                        name.ifBlank { stringResource(R.string.phone_bot_new) },
                        MascotState.Idle,
                        Modifier.size(64.dp),
                    )
                    TextButton(onClick = { shuffles++ }, enabled = !busy) {
                        Text(stringResource(R.string.phone_bot_shuffle))
                    }
                }
                OutlinedTextField(
                    value = name,
                    enabled = !busy,
                    isError = error != null,
                    onValueChange = { name = it.take(AgentDisplayName.MAX_LENGTH) },
                    label = { Text(stringResource(R.string.phone_bot_name)) },
                    placeholder = { Text(stringResource(R.string.phone_bot_name_example)) },
                    supportingText = { Text(error ?: stringResource(R.string.phone_bot_help)) },
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().testTag("phone_bot_name"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = submit,
                enabled = !busy && name.isNotBlank(),
                modifier = Modifier.testTag("phone_bot_create"),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.phone_bot_create))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.phone_cancel)) }
        },
    )
}

@Preview(name = "Bots", widthDp = 360, heightDp = 420)
@Preview(
    name = "Dark large text",
    widthDp = 320,
    heightDp = 510,
    fontScale = 1.6f,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PhoneBotsPreview() {
    MessengerTheme {
        Surface {
            val now = System.currentTimeMillis()
            val work =
                PhoneBot(
                    ProfileInfo("work"),
                    "Work and research",
                    BotSnippet(
                        "The report is ready.",
                        now - 180000,
                    ),
                )
            val personal =
                PhoneBot(ProfileInfo("default"), "Personal", BotSnippet("I found two flights.", now - 7200000))
            HermesScaffold(
                title = { Text(stringResource(R.string.phone_bots)) },
                drawerGesturesEnabled = false,
                showConnectionBanner = false,
                onRefresh = {},
                actions = {
                    HermesIconButton(Icons.Outlined.Add, stringResource(R.string.phone_bot_new), {})
                },
            ) {
                BotContacts(listOf(work, personal, PhoneBot(ProfileInfo("books"), "Books")), "work", false, {}, {})
            }
        }
    }
}

@Preview(name = "Chat", widthDp = 320, fontScale = 1.6f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PhoneBotHeaderPreview() {
    MessengerTheme {
        Surface {
            PhoneHeader({}, {}, {}, PhoneBot(ProfileInfo("work"), "Work"), {})
        }
    }
}
