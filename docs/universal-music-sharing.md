# Universal music sharing

The existing `/s/:id` song links remain valid. They play a published song to a signed-out recipient only while the artist's public share switch is on. Use **Send a link** and **Copy the link** from the song menu. The app emits the canonical website URL, including when sharing from Android. An already-shared song link can be sent by other users. Drafts, battle-only entries, unpublished or removed tracks, stems and restricted artist accounts remain outside these public routes.

Artists can share their profiles through **Share artist profile**. Publishing an artist link is an explicit opt-in. A public profile shows the display name, handle, avatar and public song links, without exposing private profile fields. The canonical public route is `/artist/:handle`. The established `/u/:handle` community route continues to work as before. Both public pages include canonical and social preview metadata and a browser continuation link. Existing Android deep links remain available on song pages.

Android uses its share chooser with clipboard fallback. The browser and Windows use Web Share when available and copy otherwise. Revocation and moderation are enforced on fresh HTML, artwork and audio requests. Public routes bypass the offline service worker cache. Third-party preview caches or copies already made by recipients are outside Deivox's control.

Apply additive migration `0036_public_artist_links.sql` after checking the final migration sequence. If the release uses a different HTTPS origin, set `PUBLIC_SITE_ORIGIN` to that origin in the social Worker. With no override the existing Deivox website is canonical. Test the linked profile and audio with a signed-out phone and desktop browser on the staged Worker.

### Android beta and public launch

The Android share sheet sends the public HTTPS song page. It also converts older Workers' relative song links to the website address. The browser player stays available during closed beta, including to people without Deivox or a Play invite.

Once public Android access is approved and verified, set the social Worker's `PUBLIC_ANDROID_APP_HANDOFF` variable to `true`. The same public links will then offer **Open in Deivox for Android**. This button uses the existing song deep link. A signed-out recipient can sign in and continue to the linked song. The page keeps its browser player and does not automatically redirect. Verify the button on the public Play build with the app installed, and verify playback on a device without the app before enabling it.
