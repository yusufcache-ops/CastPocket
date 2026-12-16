package com.castpocket.app

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.castpocket.app.databinding.ActivityMainBinding

/**
 * Tek ekran, üç sayfa: Ana sayfa, Sahne ve Ses, Ayarlar.
 * Sayfalar arasında parmakla sağa/sola kaydırarak ya da alt menüden geçilir.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        const val PAGE_HOME = 0
        const val PAGE_SCENES = 1
        const val PAGE_SETTINGS = 2
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var tabs: List<View>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.root, binding.pager, binding.navBar, padContent = false)

        binding.pager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount() = 3
            override fun createFragment(position: Int): Fragment = when (position) {
                PAGE_SCENES -> ScenesFragment()
                PAGE_SETTINGS -> SettingsFragment()
                else -> HomeFragment()
            }
        }
        binding.pager.offscreenPageLimit = 2

        tabs = listOf(binding.navHome, binding.navScenes, binding.navSettings)
        tabs.forEachIndexed { i, tab -> tab.setOnClickListener { goTo(i) } }
        binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                tabs.forEachIndexed { i, tab -> tab.isSelected = i == position }
            }
        })
        tabs[PAGE_HOME].isSelected = true
    }

    fun goTo(page: Int) {
        binding.pager.currentItem = page
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Geri tuşu önce ana sayfaya döner
        if (binding.pager.currentItem != PAGE_HOME) goTo(PAGE_HOME)
        else @Suppress("DEPRECATION") super.onBackPressed()
    }
}
