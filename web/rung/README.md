# Rung web app

Next.js testnet interface for clients, freelancers, dispute reviewers, and identity
reviewers. The contract is authoritative for escrow state. Backend metadata and
AI recommendations are supplemental; an authorized human decides each dispute.

## Run locally

1. Install Node.js 22.22.2–22.x, 24.15.0–24.x, or 26+ and run `npm ci`.
2. Copy `.env.example` to `.env.local`. Set the public testnet contract and token
   IDs, public arbiter address, RPC URL, and backend URL. Never put secrets here.
3. Start PostgreSQL, the backend and, for AI analysis, the separate Python agent.
4. Run `npm run dev`, open `http://localhost:3000`, and connect a funded Freighter
   account configured for testnet.

The browser keeps the backend access token in memory. Reconnect after refreshing or
changing accounts. Amounts are token base units; windows are seconds. A wallet
transaction is shown as confirmed only after Stellar RPC returns `SUCCESS`. If its
outcome is unknown, inspect the displayed transaction hash before retrying.

If connection fails, install or enable Freighter in the same browser as the app,
unlock it, select Stellar testnet, and approve the connection and sign-in prompts.
Check `http://localhost:8080/health` and the backend CORS origin if the backend is
unreachable. Restart the frontend after editing `.env.local`. A missing or stalled
extension, wrong network, or stalled backend now shows a specific error and allows
the connection to be retried.

Job creation and metadata storage are separate operations. If funding succeeds but
metadata storage fails, retry it in the creation screen; after a refresh, open the
job ID and use **Restore job metadata**. Only the on-chain client can store it.

`npm run lint`, `npm run build`, and `npm test` check the frontend; `npm test`
includes both utility and simulated React interaction tests. Wallet and live-chain interaction still require a configured deployment.

Use HTTPS for non-local backend and Stellar RPC URLs. Tokens remain in browser memory.
The backend allows configured frontend origins to use GET, POST, PUT and DELETE.
