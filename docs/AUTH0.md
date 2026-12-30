# Auth0 setup (Free plan)

1. **API**: Applications > APIs > Create. Identifier `https://api.legacy.local`
   (must equal `AUTH0_AUDIENCE`), signing RS256, turn on **Allow Offline Access**.
2. **Application**: Applications > Create > Single Page Application. Set
   Allowed Callback URLs, Logout URLs and Web Origins to your `PUBLIC_URL`
   (for local use `http://localhost:8000`). Turn on refresh token rotation.
3. **Action**: Actions > Triggers > post-login. Add this Action and apply it.
   The API needs these claims to create accounts.

```js
exports.onExecutePostLogin = async (event, api) => {
  const ns = 'https://legacy.qwerty/';
  api.accessToken.setCustomClaim(ns + 'email', event.user.email);
  api.accessToken.setCustomClaim(ns + 'email_verified', event.user.email_verified);
  api.accessToken.setCustomClaim(ns + 'name', event.user.name);
};
```

4. Keep email verification on for the database connection. A new user verifies
   the email, then signs in (again) to get in.
5. Put the domain and client ID in `.env`. The client ID is public; sign-in
   does not need a client secret.

## Admin access and account management

The first `SYSTEM_ADMIN` is bootstrapped by adding a verified email to
`ADMIN_EMAILS`, creating that identity in Auth0, and signing in once. After
that, authorized administrators manage users from **Administration → Users**.

Digital Legacy uses two separate authorities:

- **Auth0 authenticates users.** It owns passwords, email verification, and
  sign-in blocking.
- **Digital Legacy authorizes application actions.** Roles such as
  `SYSTEM_ADMIN`, `SUPPORT_ADMIN`, and `CONTENT_MODERATOR` are stored in the
  local `users` table. They are intentionally not mirrored to Auth0 roles, so
  there is one source of truth for application permissions.

To enable Auth0 actions from the admin interface:

1. Create a **Machine to Machine Application** in Auth0 and authorize it for
   the **Auth0 Management API** with only `create:users`, `update:users`, and
   `delete:users`.
2. Set `AUTH0_MGMT_CLIENT_ID` and `AUTH0_MGMT_CLIENT_SECRET` in the backend
   environment (`.env` locally, deployment secrets in production). Never put
   the M2M secret in frontend configuration or source control.
3. Set `AUTH0_DB_CONNECTION` to the exact name of the tenant's enabled
   database connection. `AUTH0_CLIENT_ID` remains the public SPA client ID.
4. Restart/redeploy the API so it receives the configuration.

From the Users screen:

- **Invite** creates a database identity in Auth0, requests email verification
  and password setup, and creates the matching local account. Only a
  `SYSTEM_ADMIN` can assign privileged application roles.
- **Block / Unblock** updates Auth0 and the local account status. The API also
  rejects requests from locally suspended accounts, including requests using
  an already-issued access token.
- **Reset password** asks Auth0 to send its password-reset email.
- **Delete identity** is available only to a `SYSTEM_ADMIN`. It permanently
  deletes the Auth0 identity and purges the local account and its owned
  application records. The interface requires confirmation.

Successful and failed administrative operations appear in **Administration →
Audit**, with actor/role, target, request metadata, outcome, and before/after
changes. Auth0 login and email-verification activity remains in the Auth0
tenant's own logs.
