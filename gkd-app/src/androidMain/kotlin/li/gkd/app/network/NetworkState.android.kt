package li.gkd.app.network

// AutoAndroid deliberately removes INTERNET from the merged Android manifest.
actual fun isNetworkRequestAllowed(): Boolean = false
