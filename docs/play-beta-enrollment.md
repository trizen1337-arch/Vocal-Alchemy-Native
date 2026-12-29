# First 100 Android beta

Apply `0035_first_100.sql` in staging after account continuity's `0034`. Enrollment appears during recovery-code onboarding and in settings. It is optional. A signed-in user consents to Google verification for Play testing, and the Worker checks the signed claim using the existing OAuth flow. Verified non-Gmail Google addresses are accepted here. The address is used for the testing queue and does not create an account alias or modify a Google link. An existing user whose age is unknown enters a neutral birthday for this request. The birthday is classified in memory and does not change their account record.

## Owner workflow

1. In **Android beta**, review the existing internal-test roster in Play Console. Set the capacity (initially 100) and enter the count of existing seats that do not have a named entry in Deivox. Leave approvals closed until those counts have been checked. Capacity includes external seats, approved reservations and confirmed enrollments.
2. Approve or decline requests. A request can be waitlisted manually or automatically when capacity is full. Waitlisted requests are selected by the owner for approval when capacity becomes available.
3. Export the approved addresses, one per line. Add them to the existing Play Console tester list without replacing unrelated testers. After checking the Console list, confirm each as enrolled in Deivox. The opt-in link becomes visible at that point. Confirmation indicates roster access, and the tester still needs to open the opt-in link using the same Google account.
4. For a tester already added manually, record their address as confirmed only after checking Play Console. If they were counted in External seats, select that option to move the seat to the named entry atomically.
5. Withdrawal hides the opt-in link immediately. An approved or enrolled reservation still counts until the owner confirms that the address is absent from Play Console. A seat cannot be reclaimed by lowering the configured capacity below the current use. After confirming removal, release the reservation and review the waitlist.

The live tester roster, approval, exports and confirmations are release operations. Browser, Windows, APK and guest Studio access are independent of the Play list.
