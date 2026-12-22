package com.smartmarket.kiosk

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import coil.load

/** Local promotional artwork. The extra pages at each end enable a continuous loop. */
class CompanionCarousel(context: Context, private val onBanner: (Int) -> Unit) : LinearLayout(context) {
    private val banners = intArrayOf(R.drawable.companion_fresh,R.drawable.companion_pantry,R.drawable.companion_trolley)
    private val labels = arrayOf("Shop Fresh", "Browse Staples", "Explore Smart Trolley")
    private val pager = ViewPager2(context)
    private val dots = LinearLayout(context)
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var animator: android.animation.ValueAnimator? = null
    private val auto = Runnable { if (running && pager.scrollState == ViewPager2.SCROLL_STATE_IDLE) animateNext() }
    private fun animateNext(){
        if((android.os.Build.VERSION.SDK_INT >= 26 && !android.animation.ValueAnimator.areAnimatorsEnabled()) || !pager.beginFakeDrag()){
            pager.setCurrentItem(pager.currentItem+1,false);schedule();return
        }
        var previous=0f
        animator=android.animation.ValueAnimator.ofFloat(0f,-pager.width.toFloat()).apply{
            duration=500;interpolator=android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener{a->val current=a.animatedValue as Float;if(pager.isFakeDragging)pager.fakeDragBy(current-previous);previous=current}
            addListener(object:android.animation.AnimatorListenerAdapter(){override fun onAnimationEnd(animation:android.animation.Animator){if(pager.isFakeDragging)pager.endFakeDrag();animator=null;schedule()}})
            start()
        }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun logical(position: Int) = (position+banners.size-1)%banners.size

    init {
        orientation = VERTICAL
        addView(pager, LayoutParams(-1,dp(170)))
        pager.offscreenPageLimit=1
        pager.adapter=object: RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount()=banners.size+2
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val image=ImageView(context).apply {
                    layoutParams=RecyclerView.LayoutParams(-1,-1)
                    scaleType=ImageView.ScaleType.FIT_CENTER
                    isClickable=true; isFocusable=true
                }
                return object: RecyclerView.ViewHolder(image) {}
            }
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val index=logical(position)
                (holder.itemView as ImageView).apply {
                    load(banners[index]) { crossfade(false) }
                    contentDescription=labels[index]
                    setOnClickListener { if(pager.scrollState==ViewPager2.SCROLL_STATE_IDLE) onBanner(index) }
                }
            }
        }
        dots.gravity=android.view.Gravity.CENTER
        repeat(banners.size){ dots.addView(View(context),LayoutParams(dp(8),dp(8)).apply{setMargins(dp(4),dp(12),dp(4),dp(12))}) }
        addView(dots,LayoutParams(-1,-2))
        pager.setCurrentItem(1,false)
        updateDots(0)
        pager.registerOnPageChangeCallback(object:ViewPager2.OnPageChangeCallback(){
            override fun onPageSelected(position:Int){updateDots(logical(position))}
            override fun onPageScrollStateChanged(state:Int){
                handler.removeCallbacks(auto)
                if(state==ViewPager2.SCROLL_STATE_IDLE){
                    when(pager.currentItem){0->pager.setCurrentItem(banners.size,false);banners.size+1->pager.setCurrentItem(1,false)}
                    schedule()
                }
            }
        })
        (pager.getChildAt(0) as RecyclerView).setOnTouchListener { _,event ->
            when(event.actionMasked){android.view.MotionEvent.ACTION_DOWN->handler.removeCallbacks(auto);android.view.MotionEvent.ACTION_UP,android.view.MotionEvent.ACTION_CANCEL->schedule()}
            false
        }
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);if(w>0&&pager.layoutParams.height!=w/2){pager.layoutParams=pager.layoutParams.apply{height=w/2}}}
    private fun updateDots(index:Int){repeat(dots.childCount){i->dots.getChildAt(i).background=android.graphics.drawable.GradientDrawable().apply{shape=android.graphics.drawable.GradientDrawable.OVAL;setColor(context.getColor(if(i==index)R.color.sm_green else R.color.sm_divider))}}}
    private fun schedule(){handler.removeCallbacks(auto);if(running)handler.postDelayed(auto,5000)}
    fun start(){running=true;schedule()}
    fun stop(){running=false;handler.removeCallbacks(auto);animator?.cancel();animator=null}
    override fun onDetachedFromWindow(){stop();super.onDetachedFromWindow()}
}
