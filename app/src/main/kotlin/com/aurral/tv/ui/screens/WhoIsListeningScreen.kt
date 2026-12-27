package com.aurral.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.ui.components.Text
import com.aurral.tv.core.Session
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalPlayer
import com.aurral.tv.ui.components.Pressable
import com.aurral.tv.ui.components.Round
import com.aurral.tv.ui.components.focusRing
import kotlinx.coroutines.delay

/**
 * Shown when the app opens with more than one user saved on this TV, so
 * whoever is listening plays and scrobbles as themselves.
 */
@Composable
fun WhoIsListeningScreen(current: Session, onDone: () -> Unit) {
    val app = LocalApp.current
    val player = LocalPlayer.current
    val accounts by app.store.accounts.collectAsState()
    val people = listOf(current) + accounts
    val severalServers = accounts.any { it.serverUrl != current.serverUrl }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 96.dp, vertical = 64.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Who's listening?", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(36.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(28.dp), contentPadding = PaddingValues(16.dp)) {
            items(people, key = { "${it.serverUrl}|${it.user?.id}|${it.user?.username}" }) { person ->
                val isCurrent = person === current
                PersonTile(
                    name = person.displayName,
                    detail = person.address.takeIf { severalServers && person.user != null },
                    icon = null,
                    modifier = if (isCurrent) Modifier.focusRequester(firstFocus) else Modifier,
                ) {
                    if (!isCurrent) {
                        player.stop()
                        app.switchTo(person)
                    }
                    onDone()
                }
            }
            item("add") {
                PersonTile(name = "Add user", detail = null, icon = Icons.Add) {
                    player.stop()
                    // Without sign-in here, another user can only be on another server.
                    app.addUser(otherServer = current.user == null)
                    onDone()
                }
            }
        }
    }
}

@Composable
private fun PersonTile(name: String, detail: String?, icon: ImageVector?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Pressable(onClick, modifier.width(124.dp)) { focused ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(106.dp).focusRing(focused, Round).background(AurralColors.SurfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
                if (icon != null) Icon(icon, null, modifier = Modifier.size(38.dp))
                else Text(name.take(1).uppercase(), style = MaterialTheme.typography.displaySmall)
            }
            Spacer(Modifier.height(10.dp))
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = MaterialTheme.typography.labelMedium, color = AurralColors.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
