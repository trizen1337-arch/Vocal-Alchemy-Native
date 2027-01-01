# Studio Library • Beta 9 candidate

Based on integration/beta8-founder-testing at e9d0fcbc. Feature branch only. No version bump, live changes, server migration, new storage plan or simultaneous editing.

## Artist workflow

Search matches local titles, shared titles and collaborator summaries. The library menu switches between recent and alphabetical order, filters device favorites and opens Recently deleted. Mine includes personal projects plus collaborations confirmed as hosted by the current account. Offline, shared ownership is unknown. Collabs keeps linked local copies visible.

Use the project menu to invite people to an independent copy of a personal project with recorded content. The existing invitation form opens before anything is sent. Approved members can hear full takes, including trimmed audio. For an existing collaboration use Collaboration details for invitations and Earlier versions. Version restore remains host-only. An inactive editor's reservation does not indicate online presence.

Favorites follow the local project folder. Duplicate creates a new project with referenced recordings, without shared membership, spare recordings or exported mixes. Cloud-only projects must first be opened to obtain a local copy. Local status does not promise a cloud backup.

Move to Recently deleted keeps the whole folder on this device. Restore refuses to overwrite an active name. Rename the active project before retrying. Erase forever requires confirmation. There is no automatic purge. The separate keep-audio option permanently removes arrangement data and retains the recordings. Removing a local folder does not cancel a collaboration. Restore removed projects before reverting to a build without recovery controls.

## Manual verification before release

Use disposable songs and two test accounts on Android, Chromium and packaged Windows. Check narrow screens, landscape and large text.

1. Create a project, record a take and save. Favorite it, rename it, restart and find it using both sort modes and search. Duplicate and edit the copy. Reopen the original and verify audio, lyrics and edits remain independent.
2. Move the copy to Recently deleted, restart, create a name collision and verify Restore refuses to overwrite. Rename the active project, restore, play the recording and confirm the favorite persists. Exercise permanent removal only on synthetic material.
3. Invite from an existing project. Cancel first and check no invitation arrived. Then submit, accept on the other device, edit, save and check new-version text. Check Mine as host and guest, switch accounts, go offline, reconnect and check for stale metadata.
4. Disconnect the editing device. After the last heartbeat expires and the list refreshes, confirm the reservation is no longer described as live. Verify the second device cannot edit during the reservation. Check version history and restore as host.
5. Confirm that new song, beat creation, project-file export, local recovery, access restrictions and existing turn rules still work.
