package com.example.skilllink

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.skilllink.databinding.ActivityRegisterBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase

class RegisterActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRegisterBinding
    private lateinit var auth: FirebaseAuth
    private lateinit var database: FirebaseDatabase

    companion object {
        private const val ADMIN_SECRET_CODE = "SKILLADMIN74"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRegisterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        auth = FirebaseAuth.getInstance()
        database = FirebaseDatabase.getInstance("https://database-70b75-default-rtdb.firebaseio.com/")

        // Show/Hide Admin Code field based on checkbox
        binding.cbAdmin.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                binding.tilAdminCode.visibility = View.VISIBLE
            } else {
                binding.tilAdminCode.visibility = View.GONE
            }
        }

        binding.btnRegister.setOnClickListener {
            val email = binding.etEmail.text.toString().trim()
            val password = binding.etPassword.text.toString().trim()
            val confirmPassword = binding.etConfirmPassword.text.toString().trim()
            val isAdminRequested = binding.cbAdmin.isChecked
            val adminCode = binding.etAdminCode.text.toString().trim()

            if (email.isEmpty() || password.isEmpty() || confirmPassword.isEmpty()) {
                Toast.makeText(this, "Please fill all fields", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (password != confirmPassword) {
                Toast.makeText(this, "Passwords do not match", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (password.length < 6) {
                Toast.makeText(this, "Password should be at least 6 characters", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Validate Admin Secret Code if checkbox is ticked
            if (isAdminRequested && (adminCode != ADMIN_SECRET_CODE)) {
                Toast.makeText(this, "Invalid Admin Secret Code", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            binding.progressBar.visibility = View.VISIBLE
            binding.btnRegister.isEnabled = false

            auth.createUserWithEmailAndPassword(email, password)
                .addOnCompleteListener(this) { task ->
                    if (task.isSuccessful) {
                        val uid = auth.currentUser?.uid
                        // If they passed the code check, they are an admin
                        val userRole = if (isAdminRequested) "admin" else "user"
                        
                        if (uid != null) {
                            val userMap = HashMap<String, Any>()
                            userMap["role"] = userRole
                            userMap["email"] = email
                            
                            database.reference.child("users").child(uid).setValue(userMap)
                                .addOnCompleteListener { dbTask ->
                                    binding.progressBar.visibility = View.GONE
                                    binding.btnRegister.isEnabled = true
                                    if (dbTask.isSuccessful) {
                                        Toast.makeText(this, "Registration Successful ($userRole)", Toast.LENGTH_SHORT).show()
                                        startActivity(Intent(this, MainActivity::class.java))
                                        finishAffinity()
                                    } else {
                                        Toast.makeText(this, "Database Error: ${dbTask.exception?.message}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                        }
                    } else {
                        binding.progressBar.visibility = View.GONE
                        binding.btnRegister.isEnabled = true
                        Toast.makeText(this, "Registration Failed: ${task.exception?.message}", Toast.LENGTH_SHORT).show()
                    }
                }
        }

        binding.tvLogin.setOnClickListener {
            finish()
        }
    }
}
