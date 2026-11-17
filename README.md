# Classic Casino

Kithe bar game (Blackjack, Texas Hold'em, Roulette), fun points only.

- `engine/`: the rules in plain Java, checked on every build: Blackjack (`Tests.java`), Hold'em (`HoldemTests.java`, with the phone players in `HoldemBot.java`).
- `game/`: the Android game. Kithe opening (`assets/intro/`), Blackjack and Hold'em tables on a felt placed with Google AR or tap-to-place. Sounds and licenses in `game/src/main/assets/LICENSES.md`.
- `app/`: Dress Lab, the parked test app for dressing real people in the camera (MediaPipe, on the phone).
