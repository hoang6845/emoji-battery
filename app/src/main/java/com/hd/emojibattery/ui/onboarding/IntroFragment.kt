package com.hd.emojibattery.ui.onboarding

import androidx.core.view.isVisible
import androidx.core.view.doOnLayout
import com.hd.emojibattery.MainActivity
import com.hd.emojibattery.R
import com.hd.emojibattery.databinding.FragmentIntroBinding
import com.hd.emojibattery.ui.navigation.ScreenIds
import hoang.dqm.codebase.base.activity.BaseFragment

open class IntroFragment<VM : IntroViewModel> : BaseFragment<FragmentIntroBinding, VM>() {
    private val images = intArrayOf(R.drawable.intro_figma_1, R.drawable.intro_figma_2, R.drawable.intro_figma_3)
    private val titles by lazy { resources.getStringArray(R.array.onboarding_titles) }
    private val descriptions by lazy { resources.getStringArray(R.array.onboarding_descriptions) }

    override fun initView() {
        val route = arguments?.getString("screen_id")
        val index = when (route) { ScreenIds.INTRO_2 -> 1; ScreenIds.INTRO_4 -> 2; else -> 0 }
        viewModel.showPage(index)
        renderPage(index)
    }

    override fun initListener() {
        binding.root.onSwipe = { forward ->
            val pages = listOf(ScreenIds.INTRO_1, ScreenIds.INTRO_2, ScreenIds.INTRO_3, ScreenIds.INTRO_4)
            val current = pages.indexOf(arguments?.getString("screen_id"))
            val target = current + if (forward) 1 else -1
            if (target in pages.indices) (requireActivity() as MainActivity).openScreen(pages[target], false)
        }
        binding.introInlineNext.setOnClickListener { binding.buttonNext.performClick() }
        binding.buttonNext.setOnClickListener {
            val current = viewModel.page.value ?: 0
            if (current < images.lastIndex) {
                val pages = listOf(ScreenIds.INTRO_1, ScreenIds.INTRO_2, ScreenIds.INTRO_3, ScreenIds.INTRO_4)
                val next = pages.indexOf(arguments?.getString("screen_id")) + 1
                val route = pages[next]
                (requireActivity() as MainActivity).openScreen(route, false)
            } else {
                requireContext().getSharedPreferences("emoji_battery", 0).edit().putBoolean("intro_complete", true).apply()
                (requireActivity() as MainActivity).openScreen(IapConfig.screenAfterOnboarding(), false)
            }
        }
        binding.buttonSkip.setOnClickListener {
            requireContext().getSharedPreferences("emoji_battery", 0).edit().putBoolean("intro_complete", true).apply()
            (requireActivity() as MainActivity).openScreen(IapConfig.screenAfterOnboarding(), false)
        }
    }

    override fun initData() = Unit

    private fun renderPage(index: Int) {
        binding.imageIntro.setImageResource(images[index])
        binding.textTitle.text = titles[index]
        binding.textDescription.text = descriptions[index]
        binding.buttonNext.text = if (index == images.lastIndex) getString(R.string.intro_get_started) else getString(R.string.intro_next)
        binding.introInlineNext.text = binding.buttonNext.text
        binding.buttonSkip.isVisible = false
        val adPage = index == 0 || index == 2
        binding.introArtFade.isVisible = !adPage
        binding.introInlineNext.isVisible = adPage
        binding.buttonNext.isVisible = !adPage
        binding.textDescription.textSize = if (adPage) 16f else 18f
        fun positionFade() {
            if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) return
            binding.introArtFade.y = (binding.introPanelScroll.top - binding.introArtFade.height).toFloat()
        }
        binding.root.doOnLayout { positionFade() }
        binding.introPanelScroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            positionFade()
        }
        listOf(binding.indicator1, binding.indicator2, binding.indicator3, binding.indicator4).forEachIndexed { i, indicator ->
            indicator.layoutParams = indicator.layoutParams.apply { width = ((if (i == index) 17 else 10) * resources.displayMetrics.density).toInt() }
        }
        binding.indicator1.isSelected = index == 0
        binding.indicator2.isSelected = index == 1
        binding.indicator3.isSelected = index == 2
        binding.indicator4.isVisible = false
    }
}
