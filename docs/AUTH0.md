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
5. Put the domain and client ID in `.env`. The client ID is public; this app
   needs no client secret.
