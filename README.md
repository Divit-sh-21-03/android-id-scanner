# SecureIdentityParser POC 

This is a native Android proof-of-concept for the MOSIP OCR integration issue. I built this to test how we can use CameraX and Google ML Kit to scan ID cards and parse the text (Name, DOB, etc.) locally on the device.

The main focus here is keeping the data extraction secure and modular. It uses a custom heuristic parser to map the raw OCR text into form fields without sending any data to the cloud.

---

###  Core Features
* **100% Offline Processing:** No cloud APIs or network calls are made. The ML Kit vision model runs entirely on-device, meaning zero sensitive data ever leaves the phone.
* **Smart Camera Mask:** Built a custom UI overlay that forces the user to align the ID card properly before scanning. Less optical noise implies way better OCR accuracy.
* **Heuristic Data Parsing:** It doesn't just dump a wall of raw text. The parser looks for spatial anchors (like finding the word "DOB" and grabbing the date next to it) so it maps cleanly to the form fields.
* **Multilingual Out of the Box:** Configured to handle both English and local scripts (Devanagari) simultaneously.

---
### How to run:
* Clone the repo and open it in Android Studio.
* Sync Gradle to pull the ML Kit dependencies.
* Run it on a physical Android device (CameraX emulator can be a bit glitchy).

---
> **Note on the demo video:** The screen temporarily goes black when the fingerprint prompt appears. This is an expected Android OS security feature that automatically blocks screen recording during biometric authentication to protect the user's secure enclave.
