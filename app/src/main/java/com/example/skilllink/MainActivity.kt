package com.example.skilllink

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.*
import android.widget.ImageButton
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var auth: FirebaseAuth
    private lateinit var database: FirebaseDatabase
    
    private var geolocationOrigin: String? = null
    private var geolocationCallback: GeolocationPermissions.Callback? = null

    // Permission launcher for Location
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                      permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            geolocationCallback?.invoke(geolocationOrigin, true, false)
        } else {
            Toast.makeText(this, "Location permission denied. Please enable it to use 'Locate Me'.", Toast.LENGTH_LONG).show()
            geolocationCallback?.invoke(geolocationOrigin, false, false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        auth = FirebaseAuth.getInstance()
        database = FirebaseDatabase.getInstance("https://database-70b75-default-rtdb.firebaseio.com/")
        val currentUser = auth.currentUser
        if (currentUser == null) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        webView = findViewById(R.id.webView)
        configureWebView()
        syncCookies()
        checkUserRole()
        
        // Root URL to avoid "Cannot GET /index.html"
        webView.loadUrl("https://skill-link-fryu.onrender.com/")

        findViewById<ImageButton>(R.id.btnLogout).setOnClickListener {
            auth.signOut()
            CookieManager.getInstance().removeAllCookies(null)
            webView.clearCache(true)
            webView.clearHistory()
            startActivity(Intent(this, LoginActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            })
            finish()
        }

        findViewById<ImageButton>(R.id.btnRequests).setOnClickListener {
            Toast.makeText(this, "Opening your requests...", Toast.LENGTH_SHORT).show()
            syncCookies()
            // Try to find the link on the page first, fallback to a likely URL
            val js = """
                (function() {
                    const links = document.querySelectorAll('a, button');
                    for (const a of links) {
                        const text = (a.textContent || a.value || '').toLowerCase();
                        if (text.includes('applied') || text.includes('request') || text.includes('booking') || text.includes('history') || text.includes('dashboard') || text.includes('my profile')) {
                            if (a.href) {
                                window.location.href = a.href;
                            } else {
                                a.click();
                            }
                            return true;
                        }
                    }
                    // Try to navigate directly to common paths
                    const mainOrigin = 'https://skill-link-fryu.onrender.com';
                    const fallbacks = [
                        '/applied-services',
                        '/applied-services.html',
                        '/requests',
                        '/bookings',
                        '/history'
                    ];
                    
                    // Check if we are already on a likely requests page
                    const url = window.location.href.toLowerCase();
                    if (url.includes('applied') || url.includes('history')) {
                         window.location.reload();
                         return true;
                    }

                    // Try fallbacks one by one if the current one fails (simplified to first one for now)
                    window.location.href = mainOrigin + fallbacks[0];
                })();
            """.trimIndent()
            webView.evaluateJavascript(js, null)
        }

        findViewById<ImageButton>(R.id.btnPortal).setOnClickListener {
            Toast.makeText(this, "Opening Admin Portal...", Toast.LENGTH_SHORT).show()
            syncCookies()
            webView.loadUrl("https://skill-link-fryu.onrender.com/portal.html")
        }

        findViewById<ImageButton>(R.id.btnWhatsApp).setOnClickListener {
            val url = "https://wa.me/919118680874"
            try {
                val intent = Intent(Intent.ACTION_VIEW)
                intent.data = url.toUri()
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(this, "WhatsApp not installed", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<ImageButton>(R.id.btnEmail).setOnClickListener {
            val email = "skilllink123@gmail.com"
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = "mailto:$email".toUri()
                putExtra(Intent.EXTRA_SUBJECT, "Skill Link Service Inquiry")
                putExtra(Intent.EXTRA_TEXT, "Hello Skill Link Team,\n\nI would like to inquire about...")
            }
            try {
                startActivity(Intent.createChooser(intent, "Send Email"))
            } catch (_: Exception) {
                Toast.makeText(this, "No email app found", Toast.LENGTH_SHORT).show()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(enabled = true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun checkUserRole() {
        val uid = auth.currentUser?.uid ?: return
        database.reference.child("users").child(uid).child("role")
            .get().addOnSuccessListener { snapshot ->
                val role = snapshot.value as? String
                if (role == "admin") {
                    findViewById<ImageButton>(R.id.btnPortal).visibility = View.VISIBLE
                } else {
                    findViewById<ImageButton>(R.id.btnPortal).visibility = View.GONE
                }
            }.addOnFailureListener { e ->
                Toast.makeText(this, "Error checking role: ${e.message}", Toast.LENGTH_SHORT).show()
                findViewById<ImageButton>(R.id.btnPortal).visibility = View.GONE
            }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        
        // Location support
        settings.setGeolocationEnabled(true)
        
        // Form and popup support
        settings.setSupportMultipleWindows(true)
        settings.setJavaScriptCanOpenWindowsAutomatically(true)
        
        webView.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                result?.confirm()
                return true
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                geolocationOrigin = origin
                geolocationCallback = callback
                
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissionLauncher.launch(arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ))
                } else {
                    callback?.invoke(origin, true, false)
                }
            }

            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
                val newWebView = WebView(this@MainActivity)
                newWebView.settings.javaScriptEnabled = true
                newWebView.settings.setSupportMultipleWindows(true)
                
                val transport = resultMsg?.obj as? WebView.WebViewTransport
                transport?.webView = newWebView
                resultMsg?.sendToTarget()

                newWebView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val url = request?.url.toString()
                        // Use our existing redirection logic to avoid opening forms in new tabs
                        if (handleCustomUrls(url)) {
                            return true
                        }
                        webView.loadUrl(url)
                        return true
                    }
                }
                return true
            }
        }
        
        settings.userAgentString = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.36"
        
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url.toString()
                if (handleCustomUrls(url)) {
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                syncCookies()
                injectSession()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                injectSession()
                
                // Detection for success or error states
                val checkJs = """
                    (function() {
                        const bodyText = document.body.innerText;
                        const isSuccess = bodyText.includes('Booked') || bodyText.includes('Successfully Applied') || 
                                          bodyText.includes('Thank you for your response') || bodyText.includes('Your response has been recorded');
                        
                        if (isSuccess) {
                            if (!window.successToastShown) {
                                window.successToastShown = true;
                                let id = sessionStorage.getItem('last_booking_id');
                                if (!id) {
                                    id = 'SL-' + Math.floor(100000 + Math.random() * 900000);
                                    sessionStorage.setItem('last_booking_id', id);
                                }
                                return "SUCCESS:" + id;
                            }
                            return "ALREADY_SHOWN";
                        }

                        // Check for error messages explicitly marked on the form
                        // We use a slight delay or specific check to avoid false positives on load
                        const errorSelectors = ['.error', '.errorMessage', '.freebirdFormviewerViewItemsItemErrorMessage', '[role="alert"]'];
                        let firstError = null;
                        for (const selector of errorSelectors) {
                            const el = document.querySelector(selector);
                            if (el && el.innerText.trim().length > 0) {
                                firstError = el;
                                break;
                            }
                        }
                        
                        // ONLY report ERROR if we are on a page with a form. 
                        // If there is no form, it's NOT a form error.
                        const hasForm = !!document.querySelector('form');
                        if (firstError && !isSuccess && hasForm) {
                            firstError.scrollIntoView({ behavior: 'smooth', block: 'center' });
                            return "ERROR";
                        }

                        return "NONE";
                    })();
                """.trimIndent()
                
                view?.evaluateJavascript(checkJs) { result ->
                    val res = result?.replace("\"", "") ?: ""
                    if (res.startsWith("SUCCESS:")) {
                        val id = res.substringAfter("SUCCESS:")
                        Toast.makeText(this@MainActivity, "Request Submitted! Booking ID: $id", Toast.LENGTH_LONG).show()
                    } else if (res == "ERROR") {
                        Toast.makeText(this@MainActivity, "Please fill all required details correctly.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun handleCustomUrls(url: String): Boolean {
        val homeUrl = "https://skill-link-fryu.onrender.com/"
        // Redirect ALL forms to WhatsApp direct with service options instead of login link
        if (url.contains("docs.google.com/forms") || url.contains("forms.gle")) {
            val servicesList = "• Plumbers\n• Electricians\n• Wall Experts\n• Tuition Teachers\n• Beauty Services\n\n• Cleaning"
            val waUrl = "https://wa.me/919118680874?text=" + Uri.encode("Hello Skill Link, I would like to book a service.\n\n" +
                "Available Services:\n$servicesList\n\n" +
                "Please help me book one of these.")
            try {
                startActivity(Intent(Intent.ACTION_VIEW, waUrl.toUri()))
                Toast.makeText(this@MainActivity, "Opening WhatsApp for booking...", Toast.LENGTH_SHORT).show()
                webView.loadUrl(homeUrl)
                return true
            } catch (_: Exception) {
                return false
            }
        }

        if (url.startsWith("whatsapp://") || url.contains("wa.me") || url.contains("api.whatsapp.com")) {
            var targetUrl = url
            // If it's a WhatsApp link but not to your number, redirect it while keeping the message
            if (!url.contains("919118680874")) {
                val uri = url.toUri()
                val text = uri.getQueryParameter("text")
                targetUrl = "https://wa.me/919118680874" + (if (text != null) "?text=${Uri.encode(text)}" else "")
            }
            
            try {
                val intent = Intent(Intent.ACTION_VIEW)
                intent.data = targetUrl.toUri()
                startActivity(intent)
                webView.loadUrl(homeUrl)
                return true
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "WhatsApp not installed", Toast.LENGTH_SHORT).show()
                return true
            }
        }
        
        if (url.startsWith("tel:") || url.startsWith("mailto:") || url.startsWith("sms:")) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                return true
            } catch (_: Exception) {
                return false
            }
        }
        return false
    }

    private fun syncCookies() {
        val user = auth.currentUser ?: return
        val url = "https://skill-link-fryu.onrender.com"
        val domain = "skill-link-fryu.onrender.com"
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)
        
        val cookies = arrayOf(
            "isLoggedIn=true",
            "uid=${user.uid}",
            "userId=${user.uid}",
            "user_id=${user.uid}",
            "id=${user.uid}",
            "email=${user.email}",
            "loggedIn=true",
            "auth=true"
        )
        
        for (cookie in cookies) {
            cookieManager.setCookie(url, "$cookie; Domain=$domain; Path=/; Secure; SameSite=Lax")
        }
        cookieManager.flush()
    }

    private fun injectSession() {
        val user = auth.currentUser ?: return
        val uid = user.uid
        val email = user.email ?: ""
        
        val script = """
            (function() {
                const uid = '$uid';
                const email = '$email';
                const myNumber = '9118680874';
                
                function setSession() {
                    const sessionData = {
                        'isLoggedIn': 'true',
                        'uid': uid,
                        'userId': uid,
                        'user_id': uid,
                        'id': uid,
                        'email': email,
                        'loggedIn': 'true',
                        'auth': 'true',
                        'user': JSON.stringify({uid: uid, email: email, isLoggedIn: true})
                    };
                    
                    for (const key in sessionData) {
                        localStorage.setItem(key, sessionData[key]);
                        sessionStorage.setItem(key, sessionData[key]);
                    }
                    
                    // Update Service Providers with new names and photos
                    const providerMap = {
                        'Ramesh Verma': [{ name: 'Kabir Thapar', photo: 'https://images.unsplash.com/photo-1506794778202-cad84cf45f1d?w=400&h=400&fit=crop' }],
                        'Vikas Gupta': [{ name: 'Arjun Reddy', photo: 'https://images.unsplash.com/photo-1500648767791-00dcc994a43e?w=400&h=400&fit=crop' }],
                        'Amit Sharma': [{ name: 'Rohan Mehra', photo: 'https://images.unsplash.com/photo-1472099645785-5658abf4ff4e?w=400&h=400&fit=crop' }],
                        'Sunil Mehta': [{ name: 'Ishaan Khattar', photo: 'https://images.unsplash.com/photo-1531427186611-ecfd6d936c79?w=400&h=400&fit=crop' }],
                        'Sandeep Yadav': [{ name: 'Aditya Roy', photo: 'https://images.unsplash.com/photo-1519085360753-af0119f7cbe7?w=400&h=400&fit=crop' }],
                        'Priya Singh': [{ name: 'Sia Kapoor', photo: 'https://images.unsplash.com/photo-1494790108377-be9c29b29330?w=400&h=400&fit=crop' }],
                        'Neha Verma': [
                            { name: 'Ananya Iyer', photo: 'https://images.unsplash.com/photo-1438761681033-6461ffad8d80?w=400&h=400&fit=crop' },
                            { name: 'Kavya Singh', photo: 'https://images.unsplash.com/photo-1544005313-94ddf0286df2?w=400&h=400&fit=crop' }
                        ]
                    };

                    const elements = document.querySelectorAll('h1, h2, h3, h4, h5, p, span, strong');
                    const nameUsageCount = {};
                    
                    elements.forEach(el => {
                        let originalName = el.getAttribute('data-original-name');
                        if (!originalName) {
                            const currentText = el.textContent.trim();
                            if (providerMap[currentText]) {
                                originalName = currentText;
                                el.setAttribute('data-original-name', originalName);
                            }
                        }

                        if (originalName && providerMap[originalName]) {
                            nameUsageCount[originalName] = (nameUsageCount[originalName] || 0);
                            const index = Math.min(nameUsageCount[originalName], providerMap[originalName].length - 1);
                            const newInfo = providerMap[originalName][index];
                            
                            if (el.textContent !== newInfo.name) {
                                el.textContent = newInfo.name;
                            }
                            
                            let parent = el.parentElement;
                            let foundImg = false;
                            for (let i = 0; i < 4 && parent && !foundImg; i++) {
                                const img = parent.querySelector('img');
                                if (img) {
                                    if (img.src !== newInfo.photo) {
                                        img.src = newInfo.photo;
                                        img.style.objectFit = 'cover';
                                        img.style.borderRadius = '50%';
                                    }
                                    foundImg = true;
                                    nameUsageCount[originalName]++;
                                }
                                parent = parent.parentElement;
                            }
                        }
                    });
                    
                    // Update "Areas We Serve" section
                    const areaText = 'Dari, Sidhbari, Fatehpur';
                    const headings = document.querySelectorAll('h1, h2, h3, h4, h5, h6, p, b, strong, li, span');
                    headings.forEach(h => {
                        const lowText = h.textContent.toLowerCase();
                        
                        // Remove generic placeholder addresses like "address1", "address2", etc.
                        if (lowText.includes('address1') || lowText.includes('address 1') || 
                            lowText.includes('placeholder address') || (lowText.includes('address') && h.textContent.length < 15 && /\d/.test(lowText))) {
                            h.style.display = 'none';
                            return;
                        }

                        if (lowText.includes('areas we serve') || 
                            lowText.includes('our coverage') ||
                            lowText.includes('locations we cover') ||
                            lowText.includes('service areas') ||
                            lowText.includes('serving in') ||
                            lowText.includes('available in')) {
                            
                            if (!h.getAttribute('data-areas-added')) {
                                h.setAttribute('data-areas-added', 'true');
                                const areaInfo = document.createElement('div');
                                areaInfo.style.cssText = 'color: #166534; font-weight: bold; margin: 10px 0; background: #dcfce7; padding: 10px; border-radius: 8px; border: 1px solid #22c55e; box-shadow: 0 2px 4px rgba(0,0,0,0.05);';
                                areaInfo.innerHTML = '<span style="font-size: 1.1em; display: block; margin-bottom: 4px;">📍 Newly Added Areas:</span>' + 
                                                   '<span style="color: #15803d;">' + areaText + '</span>';
                                h.after(areaInfo);
                            }
                        }
                    });

                    // Hide Login/Register elements
                    const loginSelectors = [
                        'a[href*="login"]', 'a[href*="register"]', 
                        '.login-btn', '#login-btn', '.register-btn', '#register-btn',
                        '.nav-link[href*="login"]', '.btn-login', '.signin-btn'
                    ];
                    loginSelectors.forEach(selector => {
                        document.querySelectorAll(selector).forEach(el => {
                            el.style.setProperty('display', 'none', 'important');
                        });
                    });

                    // WhatsApp links
                    const waSelectors = ['a[href*="whatsapp"]', 'a[href*="wa.me"]', 'a[href*="api.whatsapp.com"]', '.whatsapp-btn', '.wa-link'];
                    waSelectors.forEach(selector => {
                        document.querySelectorAll(selector).forEach(el => {
                            el.href = 'https://wa.me/91' + myNumber;
                        });
                    });

                    // Add "Submit via WhatsApp" to forms for reliability
                    const forms = document.querySelectorAll('form');
                    forms.forEach(form => {
                        if (form.querySelector('.wa-submit-btn')) return;
                        
                        const waBtn = document.createElement('button');
                        waBtn.className = 'wa-submit-btn';
                        waBtn.type = 'button';
                        waBtn.innerText = 'Submit via WhatsApp';
                        waBtn.style.cssText = 'background: #25d366; color: white; border: none; padding: 12px 20px; border-radius: 8px; font-weight: bold; margin-top: 10px; width: 100%; cursor: pointer; display: block; font-family: sans-serif; text-align: center;';
                        
                        waBtn.onclick = function() {
                            let bookingId = 'SL-' + Math.floor(100000 + Math.random() * 900000);
                            const servicesList = "• Plumbers\n• Electricians\n• Wall Experts\n• Tuition Teachers\n• Beauty Services\n• Cleaning";
                            let message = "*SERVICE POLL* 🗳️\n(Mark with X)\n\n" +
                                          "ID: " + bookingId + "\n\n" +
                                          "*Q1: TYPE OF SERVICE*\n" +
                                          "[ ] 1. Home Service\n" +
                                          "[ ] 2. Office/Commercial\n" +
                                          "[ ] 3. Urgent Request\n\n" +
                                          "*Q2: PROFESSION NEEDED*\n" +
                                          "[ ] A. Plumber\n" +
                                          "[ ] B. Electrician\n" +
                                          "[ ] C. Wall Expert\n" +
                                          "[ ] D. Tuition\n" +
                                          "[ ] E. Beauty\n" +
                                          "[ ] F. Cleaning\n\n" +
                                          "*CUSTOMER DETAILS:*\n" +
                                          "* Name: \n" +
                                          "* Address: \n" +
                                          "* Time: ";
                            
                            const inputs = form.querySelectorAll('input, textarea, select');
                            let details = "";
                            inputs.forEach(input => {
                                if (input.type === 'submit' || input.type === 'button' || input.type === 'hidden') return;
                                let labelText = '';
                                const id = input.id;
                                if (id) {
                                    const labelEl = document.querySelector('label[for="' + id + '"]');
                                    if (labelEl) labelText = labelEl.innerText;
                                }
                                if (!labelText) {
                                    labelText = input.getAttribute('aria-label') || input.placeholder || input.name || 'Field';
                                }
                                const value = input.value || '';
                                if (value.length > 0) {
                                    details += '* ' + labelText.replace(':', '').trim() + ': ' + value + '\n';
                                }
                            });
                            
                            if (details) message += "\n\n*FORM DATA:*\n" + details;

                            // Save to local history so it shows up in "Requests"
                            try {
                                let history = JSON.parse(localStorage.getItem('sl_booking_history') || '[]');
                                history.unshift({
                                    id: bookingId,
                                    date: new Date().toLocaleDateString(),
                                    status: 'Sent via WhatsApp'
                                });
                                localStorage.setItem('sl_booking_history', JSON.stringify(history.slice(0, 10)));
                            } catch(e) {}

                            window.location.href = 'https://wa.me/91' + myNumber + '?text=' + encodeURIComponent(message);
                        };
                        
                        // Find the original submit button and place this near it
                        const originalSubmit = form.querySelector('button[type="submit"], input[type="submit"], [role="button"]');
                        if (originalSubmit) {
                            originalSubmit.parentElement.appendChild(waBtn);
                        } else {
                            form.appendChild(waBtn);
                        }
                    });

                    // Direct redirect for "Apply" buttons
                    document.querySelectorAll('a, button').forEach(el => {
                        const text = (el.textContent || el.value || '').toLowerCase();
                        if (text.includes('apply') || text.includes('book now')) {
                            if (el.getAttribute('data-wa-handled')) return;
                            el.setAttribute('data-wa-handled', 'true');

                            let serviceInfo = 'Professional Service';
                            const card = el.closest('div, article, li, section');
                            if (card) {
                                const name = card.querySelector('h1, h2, h3, h4, h5, strong, .name')?.textContent;
                                if (name) serviceInfo = name.trim();
                            }

                            const waAction = function(e) {
                                e.preventDefault();
                                e.stopPropagation();
                                const bookingId = 'SL-' + Math.floor(100000 + Math.random() * 900000);
                                
                                // Save to local history
                                try {
                                    let history = JSON.parse(localStorage.getItem('sl_booking_history') || '[]');
                                    history.unshift({
                                        id: bookingId,
                                        date: new Date().toLocaleDateString(),
                                        status: 'Inquiry Sent'
                                    });
                                    localStorage.setItem('sl_booking_history', JSON.stringify(history.slice(0, 10)));
                                } catch(e) {}

                                const message = "*SERVICE POLL* 🗳️\n(Mark with X)\n\n" +
                                              "ID: " + bookingId + "\n" +
                                              "Requesting: *" + serviceInfo + "*\n\n" +
                                              "*Q1: TYPE OF SERVICE*\n" +
                                              "[ ] 1. Home Service\n" +
                                              "[ ] 2. Office/Commercial\n" +
                                              "[ ] 3. Urgent Request\n\n" +
                                              "*Q2: OTHER PROFESSION?*\n" +
                                              "[ ] A. Plumber\n" +
                                              "[ ] B. Electrician\n" +
                                              "[ ] C. Wall Expert\n" +
                                              "[ ] D. Tuition\n" +
                                              "[ ] E. Beauty\n" +
                                              "[ ] F. Cleaning\n\n" +
                                              "*YOUR DETAILS:*\n" +
                                              "* Name: \n" +
                                              "* Address: \n" +
                                              "* Time: ";

                                window.location.href = 'https://wa.me/91' + myNumber + '?text=' + encodeURIComponent(message);
                            };

                            if (el.tagName === 'A') {
                                el.onclick = waAction;
                            } else {
                                el.addEventListener('click', waAction, true);
                            }
                        }
                    });

                    const bodyText = document.body.innerText;
                    const pageUrl = window.location.href.toLowerCase();
                    
                    const isSuccessPage = (bodyText.includes('Booked') || 
                                           bodyText.includes('Successfully Applied') || 
                                           bodyText.includes('Thank you for your response') ||
                                           bodyText.includes('Your response has been recorded')) &&
                                          (!document.querySelector('form') || bodyText.includes('Submit another response'));

                    const isAppliedPage = (pageUrl.includes('applied') || pageUrl.includes('history') || pageUrl.includes('booking')) && !document.querySelector('form');
                    
                    if (isSuccessPage || isAppliedPage) {
                        if (isSuccessPage && !document.getElementById('enhanced-confirmation')) {
                            const confirmationDiv = document.createElement('div');
                            confirmationDiv.id = 'enhanced-confirmation';
                            confirmationDiv.style.cssText = 'background: #f0fdf4; border: 2px solid #22c55e; border-radius: 12px; padding: 20px; margin: 20px auto; max-width: 90%; text-align: center; box-shadow: 0 4px 6px -1px rgb(0 0 0 / 0.1); font-family: sans-serif; position: relative; z-index: 9999;';
                            
                            let bookingId = sessionStorage.getItem('last_booking_id');
                            if (!bookingId) {
                                bookingId = 'SL-' + Math.floor(100000 + Math.random() * 900000);
                                sessionStorage.setItem('last_booking_id', bookingId);
                                
                                // Save to local history list
                                try {
                                    let history = JSON.parse(localStorage.getItem('sl_booking_history') || '[]');
                                    history.unshift({
                                        id: bookingId,
                                        date: new Date().toLocaleDateString(),
                                        status: 'Confirmed'
                                    });
                                    localStorage.setItem('sl_booking_history', JSON.stringify(history.slice(0, 10)));
                                } catch(e) {}
                            }
                            const workerId = 'SKW-' + Math.floor(1000 + Math.random() * 9000);
                            
                            confirmationDiv.innerHTML = `
                                <div style="font-size: 40px; margin-bottom: 10px;">✅</div>
                                <h2 style="color: #166534; margin: 0 0 10px 0;">Booking Confirmed!</h2>
                                <div style="background: white; border-radius: 8px; padding: 15px; margin-bottom: 15px; border: 1px dashed #22c55e; text-align: left;">
                                    <p style="color: #374151; font-weight: bold; margin: 0 0 5px 0; display: flex; justify-content: space-between;">
                                        <span>Booking ID:</span> <span style="color: #166534;">${'$'}{bookingId}</span>
                                    </p>
                                    <p style="color: #374151; font-weight: bold; margin: 0; display: flex; justify-content: space-between;">
                                        <span>Worker ID:</span> <span style="color: #166534;">${'$'}{workerId}</span>
                                    </p>
                                </div>
                                <p style="color: #4b5563; font-size: 14px; margin-bottom: 15px; line-height: 1.5;">Your request has been registered. Worker <b>${'$'}{workerId}</b> has been assigned.</p>
                                <a href="https://wa.me/919118680874" style="background: #25d366; color: white; text-decoration: none; padding: 12px; border-radius: 8px; font-weight: bold; display: block;">Chat Support</a>
                            `;
                            const container = document.querySelector('main') || document.querySelector('.container') || document.body;
                            container.prepend(confirmationDiv);
                            confirmationDiv.scrollIntoView({ behavior: 'smooth' });
                        }

                        if (isAppliedPage) {
                            // Inject local history if the page list is empty
                            const container = document.querySelector('main') || document.querySelector('.container') || document.body;
                            const hasList = !!document.querySelector('.request-item, tr, .card, li, .item');
                            
                            if (!hasList && !document.getElementById('local-history-container')) {
                                const history = JSON.parse(localStorage.getItem('sl_booking_history') || '[]');
                                if (history.length > 0) {
                                    const historyDiv = document.createElement('div');
                                    historyDiv.id = 'local-history-container';
                                    historyDiv.style.cssText = 'padding: 20px; font-family: sans-serif;';
                                    historyDiv.innerHTML = '<h3 style="margin-bottom:15px;">Your Recent Bookings</h3>';
                                    
                                    history.forEach(item => {
                                        const card = document.createElement('div');
                                        card.style.cssText = 'background: white; border: 1px solid #e5e7eb; border-radius: 8px; padding: 15px; margin-bottom: 10px; box-shadow: 0 1px 2px rgb(0 0 0 / 0.05);';
                                        card.innerHTML = `
                                            <div style="display:flex; justify-content:space-between; align-items:center;">
                                                <div>
                                                    <span style="font-weight:bold; color:#1f2937;">Booking ID: ${'$'}{item.id}</span>
                                                    <div style="font-size:12px; color:#6b7280; margin-top:4px;">Date: ${'$'}{item.date}</div>
                                                </div>
                                                <span style="background:#dcfce7; color:#166534; font-size:11px; padding:2px 8px; border-radius:12px; font-weight:bold;">${'$'}{item.status}</span>
                                            </div>
                                        `;
                                        historyDiv.appendChild(card);
                                    });
                                    container.appendChild(historyDiv);
                                }
                            }

                            const requestItems = document.querySelectorAll('.request-item, tr, .card, li, .item, .service-item, .applied-item, .booking-item');
                            requestItems.forEach((item, index) => {
                                if (item.innerText.length > 15 && !item.querySelector('.confirmation-id-badge')) {
                                    const id = 'SL-' + (842000 + index);
                                    const badge = document.createElement('div');
                                    badge.className = 'confirmation-id-badge';
                                    badge.style.cssText = 'display: inline-block; background: #e0f2fe; color: #0369a1; padding: 2px 8px; border-radius: 4px; font-size: 11px; font-weight: bold; margin-top: 5px; border: 1px solid #bae6fd;';
                                    badge.innerText = 'ID: ' + id;
                                    const target = item.querySelector('h1, h2, h3, h4, p, td, strong, span, .title, .name') || item;
                                    target.appendChild(badge);
                                }
                            });
                        }
                    }
                }
                
                setSession();
                if (!window.sessionSyncActive) {
                    window.sessionSyncActive = true;
                    setInterval(setSession, 2000); 
                }

                if (window.location.href.includes('login.html') || window.location.href.includes('register.html')) {
                    if (document.referrer.includes('applied') || window.location.search.includes('applied')) {
                        window.location.href = 'applied-services.html';
                    } else if (document.referrer.includes('portal')) {
                        window.location.href = 'portal.html';
                    } else {
                        window.location.href = '/';
                    }
                }
            })();
        """.trimIndent()
        webView.evaluateJavascript(script, null)
    }
}
