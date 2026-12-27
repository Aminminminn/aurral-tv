package com.aurral.tv.ui.screens

import androidx.compose.runtime.Composable
import com.aurral.tv.core.Session
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalPlayer
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.MenuItem

/** Opens the choice of users on this TV, on any server, for the side menu and Settings. */
@Composable
fun switchUserMenu(): () -> Unit {
    val app = LocalApp.current
    val player = LocalPlayer.current
    val menu = LocalMenu.current
    val session = LocalSession.current
    return {
        val accounts = app.store.accounts.value
        val severalServers = accounts.any { it.serverUrl != session.serverUrl }
        fun labelOf(account: Session) =
            if (severalServers && account.user != null) "${account.displayName} · ${account.address}" else account.displayName

        fun confirmRemoval(account: Session) = menu.show(
            "Remove ${labelOf(account)} and their settings from this TV?",
            listOf(
                // First, so a second press of OK by mistake removes nobody.
                MenuItem("Cancel", null) {},
                MenuItem("Remove ${account.displayName}", Icons.Close) {
                    app.removeAccount(account)
                    app.toaster.show("Removed ${account.displayName} from this TV")
                },
            ),
        )

        fun chooseRemoval() = menu.show(
            "Remove which user?",
            accounts.map { account -> MenuItem(labelOf(account), Icons.Person) { confirmRemoval(account) } } + MenuItem("Cancel", null) {},
        )

        menu.show(
            "Switch from ${session.displayName}",
            buildList {
                accounts.forEach { account ->
                    add(MenuItem(labelOf(account), Icons.Person) {
                        player.stop()
                        app.switchTo(account)
                    })
                }
                // A server without sign-in has no other users to add.
                if (session.user != null) {
                    add(MenuItem("Add another user", Icons.Add) {
                        player.stop()
                        app.addUser()
                    })
                }
                add(MenuItem("Add user on another server", Icons.Add) {
                    player.stop()
                    app.addUser(otherServer = true)
                })
                if (accounts.isNotEmpty()) add(MenuItem("Remove a user…", Icons.Close, ::chooseRemoval))
                add(MenuItem("Cancel", null) {})
            },
        )
    }
}
