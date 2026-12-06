package com.streamvault.core.ui.design.universe

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import android.text.TextUtils
import java.text.SimpleDateFormat
import java.util.*
import com.streamvault.core.ui.R

/** Rendering-only Universe adapter. All data and actions are supplied by the host. */
internal class UniverseScreen(context:Context): FrameLayout(context) {
    var model=UniverseModel()
    var theme="royal"
    var homeTheme="classic"
    val arabic=true
    val fixedClock:String?=null
    var harakFocusTag:String?=null
    var page="home"
    private var drawer=false
    private var fullscreen=false
    private var homeIndex=0
    private lateinit var stage:Stage
    val provider=UniverseHomeActions(this)
    var navigate:(UniverseAction)->Unit={}
    fun goHome()=navigate(UniverseAction.HOME)
    fun categories()=navigate(UniverseAction.LIVE)
    fun catalogue(series:Boolean)=navigate(if(series)UniverseAction.SERIES else UniverseAction.MOVIES)
    fun themeDialog()=navigate(UniverseAction.SETTINGS)
    fun openThemes()=themeDialog()
    fun back()=navigate(UniverseAction.BACK)
    private fun daysLeft()=model.daysLeft ?: "—"
    private val accent get()=when(theme){Atlas.ID->Atlas.mint;"graphite"->0xff7fe7ff.toInt();"aurora"->0xffd3b5ff.toInt();"harak"->Harak.GOLD;else->0xff518df4.toInt()}
    private val textColor get()=0xffe2eaf6.toInt()
    init {layoutDirection=View.LAYOUT_DIRECTION_LTR}
    private fun reset(wave:Boolean=false) {
        removeAllViews();stage=Stage(context).apply{theme=this@UniverseScreen.theme;waves=wave}
        addView(stage,LayoutParams(-1,-1))
        if(page!="home")BackButton.add(stage,accent){back()}
    }
    private fun text(value:String,x:Int,y:Int,w:Int,h:Int,size:Float=28f,color:Int=textColor,center:Boolean=false):TextView {
        val v=TextView(context).apply{
            text=value;setTextColor(color);gravity=if(center)Gravity.CENTER else Gravity.LEFT or Gravity.CENTER_VERTICAL
            textAlignment=View.TEXT_ALIGNMENT_VIEW_START
            typeface=Typeface.create("sans-serif",Typeface.NORMAL);includeFontPadding=false
            maxLines=1;ellipsize=TextUtils.TruncateAt.END;layoutDirection=View.LAYOUT_DIRECTION_LTR
            textDirection=View.TEXT_DIRECTION_FIRST_STRONG
        }
        stage.put(v,x,y,w,h,size);return v
    }
    private fun button(value:String,x:Int,y:Int,w:Int,h:Int,size:Float=28f,action:()->Unit):TextView =
        text(value,x,y,w,h,size).apply{
            id=View.generateViewId();isFocusable=true;isFocusableInTouchMode=true;isClickable=true
            background=if(modern)modernSurface(false) else GradientDrawable().apply{setColor(0x22020c1c);cornerRadius=12f;setStroke(2,0xff344253.toInt())}
            setOnFocusChangeListener{_,f->background=if(modern)modernSurface(f) else GradientDrawable().apply{setColor(if(f)0xff1f3f78.toInt() else 0x22020c1c);cornerRadius=12f;setStroke(if(f)4 else 2,if(f)accent else 0xff344253.toInt())}}
            setOnClickListener{action()}
        }
    /** Shared vector icon (Material Symbols Rounded 400) tinted + sized for compound drawables. */
    private fun vecIcon(res:Int,tint:Int,sizeDp:Int):android.graphics.drawable.Drawable? {
        val d=androidx.core.content.ContextCompat.getDrawable(context,res)?.mutate()?:return null
        d.setTint(tint)
        val px=(sizeDp*context.resources.displayMetrics.density).toInt()
        d.setBounds(0,0,px,px)
        return d
    }
    internal val modern get()=theme=="graphite"||theme=="aurora"
    internal fun modernSurface(focused:Boolean)=GradientDrawable().apply{
        setColor(if(focused)0xff24425a.toInt() else 0xaa152134.toInt());cornerRadius=18f
        setStroke(if(focused)4 else 2,if(focused)accent else 0xff344253.toInt())
    }
    private fun modernHome(){
        val label=if(theme=="graphite")"Graphite" else "Aurora"
        mark(74,65,76)
        text("Alaa Player3  /  $label",173,67,1200,70,52f).typeface=Typeface.DEFAULT_BOLD
        text(clock(),1555,67,278,60,40f).apply{gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL;tag="classic-home-clock"}
        text(homeDate(),1480,137,353,43,26f).apply{gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL;tag="classic-home-date"}
        text(provider.snapshot?.name?:"لا توجد قائمة تشغيل متصلة",173,143,1150,47,29f,0xffb3c5db.toInt())
        val labels=listOf("البث المباشر","الأفلام","المسلسلات","قائمة التشغيل","الإعدادات","تحديث المكتبة")
        val icons=listOf(R.drawable.ic_live_tv,R.drawable.ic_movie,R.drawable.ic_video_library,R.drawable.ic_subscriptions,R.drawable.ic_settings,R.drawable.ic_refresh)
        val cards=labels.mapIndexed{i,name->
            val col=i%3
            val x=74+col*603;val y=265+i/3*294
            button(name,x,y,558,241,41f){
                homeIndex=i
                when(i){0->categories();1->catalogue(false);2->catalogue(true);3->provider.loginDialog();4->themeDialog();5->provider.refresh()}
            }.apply{
                tag="modern-home-$i";gravity=Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM;setPadding(0,0,0,24);typeface=Typeface.DEFAULT_BOLD
            }.also{icon(icons[i],x+229,y+49,100,100)}
        }
        cards.forEachIndexed{i,v->
            val start=i/3*3
            v.nextFocusLeftId=cards[(i-1).coerceIn(start,start+2)].id
            v.nextFocusRightId=cards[(i+1).coerceIn(start,start+2)].id
            v.nextFocusUpId=cards[(i-3).takeIf{it>=0}?:i].id
            v.nextFocusDownId=cards[(i+3).takeIf{it<cards.size}?:i].id
        }
        focus(cards[homeIndex])
    }
    private fun focus(v:View) {v.requestFocus();v.post{if(findFocus()==null&&v.isAttachedToWindow)v.requestFocus()}}
    private fun chain(rows:List<View>) {rows.forEachIndexed{i,v->
        v.nextFocusUpId=rows[maxOf(0,i-1)].id;v.nextFocusDownId=rows[minOf(rows.lastIndex,i+1)].id
        v.nextFocusLeftId=v.id;v.nextFocusRightId=v.id
    }}
    private fun expiresText()=model.daysLeft
    private fun clock()=fixedClock?:SimpleDateFormat("HH:mm",Locale.getDefault()).format(Date())
    private fun homeDate()=SimpleDateFormat("dd MMMM yyyy",Locale.getDefault()).format(Date())
    private fun mark(x:Int,y:Int,size:Int) {stage.put(AlaaMark(context,if(modern)accent else 0xffb8d9ff.toInt()),x,y,size,size)}
    private fun icon(res:Int,x:Int,y:Int,w:Int,h:Int) {stage.put(ImageView(context).apply{setImageResource(res);setColorFilter(if(modern)accent else 0xffb8d9ff.toInt());scaleType=ImageView.ScaleType.FIT_CENTER},x,y,w,h)}
    fun home() {
        page="home";drawer=false;fullscreen=false;reset()
        if(homeTheme=="prayer"){prayerHome();return}
        if(modern){modernHome();return}
        if(theme=="harak"){Harak.home(this,stage);return}
        if(theme==Atlas.ID){val atlasIndex=when(homeIndex){3->4;4->3;else->homeIndex};Atlas.home(this,stage,atlasIndex){i->
            homeIndex=when(i){3->4;4->3;else->i};when(i){0->categories();1->catalogue(false);2->catalogue(true);3->themeDialog();4->provider.loginDialog();5->provider.refresh()}
        };return}
        text(provider.snapshot?.name?:"غير متصل",54,43,250,38,25f,0xff9aaec8.toInt())
        text(clock(),338,43,180,38,25f,0xff9aaec8.toInt()).tag="classic-home-clock"
        text(homeDate(),54,85,270,34,22f,0xff8096b4.toInt()).tag="classic-home-date"
        text("—",338,85,160,34,22f,0xff8096b4.toInt())
        expiresText()?.let{text(it,54,137,440,35,22f,0xff8096b4.toInt())}
        mark(738,315,90)
        text("Alaa Player3",835,326,490,72,52f)
        val labels=listOf("البث المباشر","الأفلام","المسلسلات","قائمة التشغيل","الإعدادات","تحديث المكتبة")
        val icons=listOf(R.drawable.ic_live_tv,R.drawable.ic_movie,R.drawable.ic_video_library,R.drawable.ic_subscriptions,R.drawable.ic_settings,R.drawable.ic_refresh)
        val cards=labels.mapIndexed{i,s->
            val x=50+i*310
            icon(icons[i],x+65,650,140,140)
            button(s,x,827,270,70,29f){
                homeIndex=i
                when(i){0->categories();1->catalogue(false);2->catalogue(true);3->provider.loginDialog();4->themeDialog();5->provider.refresh()}
            }.apply{contentDescription=s;gravity=Gravity.CENTER}
        }
        cards.forEachIndexed{i,v->v.nextFocusUpId=v.id;v.nextFocusDownId=v.id;v.nextFocusLeftId=cards[maxOf(0,i-1)].id;v.nextFocusRightId=cards[minOf(5,i+1)].id}
        focus(cards[homeIndex])
    }

    private fun startHomeClockTick() { removeCallbacks(clockTick);postDelayed(clockTick,60000) }
    private val clockTick=object:Runnable {
        override fun run() {
            if (page=="home") {
                findViewWithTag<TextView>("prayer-clock")?.text=prayerClock()
                findViewWithTag<TextView>("prayer-date")?.text=prayerDate()
                findViewWithTag<TextView>("classic-home-clock")?.text=clock()
                findViewWithTag<TextView>("classic-home-date")?.text=homeDate()
            }
            postDelayed(this,60000-System.currentTimeMillis()%60000)
        }
    }
    override fun onAttachedToWindow(){super.onAttachedToWindow();postDelayed(clockTick,60000)}
    override fun onDetachedFromWindow(){removeCallbacks(clockTick);super.onDetachedFromWindow()}
    private fun glass(color:Int,stroke:Int,radius:Float=24f)=surface(color,stroke).apply{cornerRadius=radius}
    private fun prayerDate()=SimpleDateFormat("dd MMMM yyyy",Locale.getDefault()).format(Date())
    private fun prayerClock()=fixedClock?:SimpleDateFormat("HH:mm",Locale.getDefault()).format(Date())
    private fun prayerHome(){
        stage.put(PrayerBackdrop(context),0,0,1920,1080)
        stage.put(GlassContour(context,0xff329fff.toInt(),35f),48,54,1824,158)
        stage.put(View(context).apply{background=glass(0xd00b1429.toInt(),0xff59bfff.toInt(),35f)},48,54,1824,158)
        stage.put(AlaaMark(context,0xffd96af6.toInt()),49,52,100,100)
        text(provider.snapshot?.name?:"Not connected",174,46,340,39,29f,Color.WHITE)
        text(prayerDate(),174,91,350,30,22f,Color.WHITE).tag="prayer-date"
        stage.put(View(context).apply{background=surface(0x8887cfff.toInt())},532,54,2,100)
        text("(Days Left: "+daysLeft()+")",174,135,340,30,21f,Color.WHITE)
        text(prayerClock(),560,58,250,75,56f,Color.WHITE,true).apply{tag="prayer-clock";typeface=Typeface.DEFAULT_BOLD}
        text("—",560,133,250,28,25f,Color.WHITE,true)
        stage.put(MosqueArt(context),797,27,238,158)
        stage.put(View(context).apply{background=glass(0x440b1931,0xaa58c6ee.toInt(),20f)},1029,26,850,161)
        text("أوقات الصلاة",1045,27,800,28,24f,Color.WHITE,true)
        text(model.prayer?.location.orEmpty(),1045,56,800,25,20f,Color.WHITE,true)
        val state=model.prayer
        val names=listOf("الفجر","الظهر","العصر","المغرب","العشاء")
        for(i in 0..4){
            val x=1045+i*166
            stage.put(GlassContour(context,0xff23ddff.toInt(),23f).apply{tag="prayer-next-outline-$i";visibility=if(state?.next==i)View.VISIBLE else View.GONE},x-13,69,182,125)
            stage.put(View(context).apply{tag="prayer-time-card-$i";background=glass(if(state?.next==i)0xb00d6995.toInt() else 0x33090f24,if(state?.next==i)0xff67ecff.toInt() else 0x226a87a7,23f)},x,82,156,99)
            stage.put(PrayerSymbol(context,i),x+49,84,58,33)
            text(names[i],x,115,156,28,20f,Color.WHITE,true)
            text(state?.values?.get(i)?:"--:--",x,146,156,30,26f,Color.WHITE,true).tag="prayer-time-value-$i"
        }
        text(if(state==null)"Prayer times unavailable" else if(state.stale)"Offline · last saved times" else "",1110,202,700,30,20f,Color.WHITE,true).apply{
            tag="prayer-times-status";visibility=if(state==null||state.stale)View.VISIBLE else View.GONE
        }
        stage.put(AlaaMark(context,0xffd96af6.toInt()),633,326,115,115)
        val logo=android.text.SpannableString("Alaa Player3")
        logo.setSpan(android.text.style.ForegroundColorSpan(0xff37c5ff.toInt()),9,logo.length,0)
        text("",770,341,620,84,58f,Color.WHITE).apply{text=logo;typeface=Typeface.DEFAULT_BOLD;setShadowLayer(12f,0f,3f,Color.BLACK)}
        val colors=listOf(0xff169bff.toInt(),0xffff832a.toInt(),0xffb34ef0.toInt(),0xff22d5dc.toInt(),0xffee65bf.toInt(),0xff46dd93.toInt())
        val labels=listOf("البث المباشر","الأفلام","المسلسلات","تغيير المصدر","الإعدادات","تحديث القائمة")
        val icons=listOf(R.drawable.ic_live_tv,R.drawable.ic_movie,R.drawable.ic_video_library,R.drawable.ic_server,R.drawable.ic_settings,R.drawable.ic_refresh)
        val cards=labels.mapIndexed{i,label->
            val x=96+i*292;val color=colors[i]
            val rim=NeonRim(context,color);stage.put(rim,x-14,543,292,330)
            val v=button("",x,560,264,296){
                homeIndex=i;when(i){0->categories();1->catalogue(false);2->catalogue(true);3->provider.loginDialog();4->themeDialog();5->provider.refresh()}
            }
            v.contentDescription=label
            fun paint(f:Boolean){
                val bright=color
                val lift=if(f)1.15f else 1f
                val lifted=android.graphics.Color.rgb((Color.red(bright)*lift).toInt().coerceAtMost(255),(Color.green(bright)*lift).toInt().coerceAtMost(255),(Color.blue(bright)*lift).toInt().coerceAtMost(255))
                val dark=android.graphics.Color.rgb((Color.red(lifted)*.26f).toInt(),(Color.green(lifted)*.26f).toInt(),(Color.blue(lifted)*.26f).toInt())
                v.background=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,intArrayOf(lifted,dark)).apply{cornerRadius=26f;setStroke(if(f)4 else 3,if(f)Color.WHITE else color)}
            }
            paint(false);v.setOnFocusChangeListener{_,f->paint(f);rim.active=f;rim.invalidate()}
            stage.put(ImageView(context).apply{setImageResource(icons[i]);setColorFilter(Color.WHITE);alpha=.95f},x+82,604,123,123)
            stage.put(View(context).apply{background=glass(0x66000000,0x66000000,12f)},x+7,752,250,74)
            text(label,x+7,762,250,62,29f,Color.WHITE,true).typeface=Typeface.DEFAULT_BOLD
            stage.put(GlassContour(context,color,5f),x+68,821,150,43)
            stage.put(View(context).apply{background=glass(color,color,5f)},x+88,840,110,7)

            v
        }
        cards.forEachIndexed{i,v->v.nextFocusLeftId=cards[maxOf(0,i-1)].id;v.nextFocusRightId=cards[minOf(5,i+1)].id;v.nextFocusUpId=v.id;v.nextFocusDownId=v.id}
        stage.put(GlassContour(context,0xff53bcff.toInt(),32f),96,966,510,94)
        text("القائمة: "+(provider.snapshot?.name?:"غير متصل"),141,982,430,64,26f,Color.WHITE,true).background=glass(0xd0091429.toInt(),0xff73ceff.toInt(),32f)
        for(j in 0..2){
            stage.put(View(context).apply{background=surface(Color.WHITE)},69,1011+j*13,5,3)
            stage.put(View(context).apply{background=surface(Color.WHITE)},80,1011+j*13,17,3)
        }
        focus(cards[homeIndex])
    }

}
