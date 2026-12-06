package com.streamvault.core.ui.design.universe

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.KeyEvent
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.target
import com.streamvault.core.ui.design.AppPalette

/** Six independent native scenes, not aliases for a StreamVault palette. */
enum class UniverseAppearance(val nativeId:String) {
    ROYAL("royal"), PRAYER("royal"), HARAK("harak"), ATLAS("atlas"), GRAPHITE("graphite"), AURORA("aurora");
    companion object {
        fun fromTheme(id:String):UniverseAppearance? = when(id) {
            AppPalette.UNIVERSE_ROYAL_ID -> ROYAL
            AppPalette.UNIVERSE_PRAYER_ID -> PRAYER
            AppPalette.UNIVERSE_HARAK_ID -> HARAK
            AppPalette.UNIVERSE_ATLAS_ID -> ATLAS
            AppPalette.UNIVERSE_GRAPHITE_ID -> GRAPHITE
            AppPalette.UNIVERSE_AURORA_ID -> AURORA
            else -> null
        }
    }
}
val LocalUniversePrayerState=staticCompositionLocalOf<UniversePrayerState?> { null }
val LocalUniverseAppearance=staticCompositionLocalOf<UniverseAppearance?> { null }
enum class UniverseAction { HOME,LIVE,MOVIES,SERIES,SETTINGS,PROVIDERS,REFRESH,FAVORITES,RECENT,SEARCH,BACK }
data class UniverseEntry(val id:String,val name:String,val kind:String,val icon:String?=null,val plot:String="",val metadata:String="",val favorite:Boolean=false,val onFavorite:(()->Unit)?=null,val action:()->Unit={})
data class UniverseCategory(val id:String,val name:String,val selected:Boolean=false,val onHide:(()->Unit)?=null,val action:()->Unit={})
data class UniverseSort(val id:String,val label:String,val available:Boolean=true,val action:()->Unit)
data class UniverseSearch(val query:String,val onQuery:(String)->Unit)
data class UniversePrayerState(val values:List<String>,val location:String,val next:Int=-1,val stale:Boolean=false)
data class UniverseModel(
    val title:String="", val providerName:String?=null,val daysLeft:String?=null,
    val entries:List<UniverseEntry> = emptyList(),val categories:List<UniverseCategory> = emptyList(),
    val liveCount:Int=0,val movieCount:Int=0,val seriesCount:Int=0,
    val loading:Boolean=false,val error:String?=null,val hasMore:Boolean=false,
    val onLoadMore:()->Unit={},val prayer:UniversePrayerState?=null,
    val preview:UniverseEntry?=null,val previewStatus:String?=null,
    val orderScope:String="",val search:UniverseSearch?=null,val sorts:List<UniverseSort> = emptyList(),val sortLabel:String="الترتيب الافتراضي",
    val settings:Boolean=false, val detail:UniverseEntry?=null,val actions:List<UniverseCategory> = emptyList()
) {
    internal fun visualKey()=listOf(title,providerName,daysLeft,entries.map{listOf(it.id,it.kind,it.name,it.icon,it.plot,it.metadata,it.favorite,it.onFavorite!=null)},
        categories.map{listOf(it.id,it.name,it.selected,it.onHide!=null)},liveCount,movieCount,seriesCount,loading,error,hasMore,orderScope,search?.query,sortLabel,sorts.map{listOf(it.id,it.label,it.available)},
        prayer,preview?.let{listOf(it.id,it.name,it.icon)},previewStatus,settings,detail?.let{listOf(it.id,it.kind,it.name,it.icon,it.plot,it.metadata,it.favorite,it.onFavorite!=null)},actions.map{listOf(it.id,it.name,it.selected,it.onHide!=null)})
}
internal class UniverseHomeActions(private val screen:UniverseScreen) {
    data class Snapshot(val name:String)
    val snapshot get()=screen.model.providerName?.let(::Snapshot)
    fun homeEntries()=screen.model.entries
    fun homeCount(kind:String)=when(kind){"live"->screen.model.liveCount;"movie"->screen.model.movieCount;else->screen.model.seriesCount}
    fun showQuickSearch()=screen.navigate(UniverseAction.SEARCH)
    fun loginDialog()=screen.navigate(UniverseAction.PROVIDERS)
    fun refresh()=screen.navigate(UniverseAction.REFRESH)
    fun openSaved(kind:String)=screen.navigate(if(kind=="favorites")UniverseAction.FAVORITES else UniverseAction.RECENT)
    fun openHomeEntry(entry:UniverseEntry)=screen.model.entries.firstOrNull{it.id==entry.id}?.action?.invoke()
    fun homeArtwork(entry:UniverseEntry,image:ImageView)=loadUniverseArtwork(entry,image)
}
internal fun loadUniverseArtwork(entry:UniverseEntry,image:ImageView) {
    // Reuse the application's Coil pipeline, including its cache and network configuration.
    // Never interpret playlist artwork as local file/content URIs.
    val uri=runCatching{java.net.URI(entry.icon.orEmpty())}.getOrNull() ?: return
    if(uri.scheme?.lowercase() !in setOf("https","http") || uri.host.isNullOrBlank())return
    SingletonImageLoader.get(image.context).enqueue(ImageRequest.Builder(image.context)
        .data(uri.toASCIIString()).size(540,640).target(image).build())
}

/** Originals use a logical 1920x1080 canvas and native focus targets. */
@Composable
fun UniverseScene(
    appearance:UniverseAppearance, model:UniverseModel, home:Boolean=false,
    onNavigate:(UniverseAction)->Unit={}, modifier:Modifier=Modifier,
    livePreview:(@Composable ()->Unit)?=null
) {
    val contentModel=if(model.prayer==null)model.copy(prayer=LocalUniversePrayerState.current)else model
    androidx.compose.foundation.layout.BoxWithConstraints(modifier=modifier.fillMaxSize()) {
        AndroidView(modifier=Modifier.fillMaxSize(), factory={ context -> UniverseSceneHost(context) },
            update={it.bind(appearance,contentModel,home,onNavigate)})
        if(livePreview!=null){
            val rect=universeLiveVideoRect(appearance)
            val scale=minOf(maxWidth.value/1920f,maxHeight.value/1080f)
            val x=(maxWidth.value-1920f*scale)/2f+rect.x*scale
            val y=(maxHeight.value-1080f*scale)/2f+rect.y*scale
            androidx.compose.foundation.layout.Box(Modifier
                .offset(x.dp,y.dp).size((rect.w*scale).dp,(rect.h*scale).dp)) { livePreview() }
        }
    }

}
internal class UniverseSceneHost(context:Context):android.widget.FrameLayout(context) {
    private var visual:Any?=null
    private var appearance=UniverseAppearance.ROYAL
    private var model=UniverseModel()
    private var navigate:(UniverseAction)->Unit={}
    private var offset=0
    private var categoryOffset=0
    private var home=false
    private var homeView:UniverseScreen?=null
    fun bind(a:UniverseAppearance,m:UniverseModel,h:Boolean,n:(UniverseAction)->Unit) {
        val key=listOf(a,m.visualKey(),h)
        val reset=appearance!=a || home!=h || model.title!=m.title || model.categories.firstOrNull{it.selected}?.id!=m.categories.firstOrNull{it.selected}?.id
        if(reset)cancelMove()
        model=m;navigate=n
        updateSearchResults()
        homeView?.apply{model=m;this.navigate=n}
        if(visual==key)return
        visual=key;appearance=a;home=h
        if(reset){offset=0;categoryOffset=0}
        render()
    }
    private fun render() {
        val focusTag=findFocus()?.tag
        val previousHome=homeView
        removeAllViews();homeView=null
        if(home) {
            val view=(previousHome ?: UniverseScreen(context)).apply{
                model=this@UniverseSceneHost.model;theme=appearance.nativeId
                homeTheme=if(appearance==UniverseAppearance.PRAYER)"prayer" else "classic"
                navigate={this@UniverseSceneHost.navigate(it)}
            }
            homeView=view;addView(view,LayoutParams(-1,-1));view.home();return
        }
        val stage=Stage(context).apply{theme=appearance.nativeId}
        addView(stage,LayoutParams(-1,-1))
        if(model.settings)renderSettings(stage) else if(model.detail?.kind=="series")renderEpisodes(stage) else if(model.detail!=null)renderDetail(stage) else renderBrowse(stage)
        if(focusTag!=null)stage.findViewWithTag<View>(focusTag)?.requestFocus()
    }
    private val atlas get()=appearance==UniverseAppearance.ATLAS
    private val harak get()=appearance==UniverseAppearance.HARAK
    private val accent get()=when(appearance){
        UniverseAppearance.ATLAS->Atlas.mint;UniverseAppearance.HARAK->Harak.GOLD
        UniverseAppearance.GRAPHITE->0xff7fe7ff.toInt();UniverseAppearance.AURORA->0xffd3b5ff.toInt()
        else->0xff518df4.toInt()
    }
    private fun label(s:Stage,t:String,x:Int,y:Int,w:Int,h:Int,size:Float=28f):TextView {
        if(atlas)return Atlas.label(s,t,x,y,w,h,size,right=false)
        if(harak)return Harak.label(s,t,x,y,w,h,size)
        return TextView(context).apply{
            text=t;setTextColor(Color.WHITE);gravity=Gravity.CENTER_VERTICAL
            textDirection=View.TEXT_DIRECTION_FIRST_STRONG;maxLines=1
            ellipsize=android.text.TextUtils.TruncateAt.END;includeFontPadding=false
            s.put(this,x,y,w,h,size)
        }
    }
    private fun button(s:Stage,t:String,x:Int,y:Int,w:Int,h:Int,action:()->Unit):TextView {
        if(atlas)return Atlas.row(s,t,x,y,w,h,leftText=true,action=action)
        if(harak)return Harak.button(s,t,x,y,w,h,action=action)
        return label(s,t,x,y,w,h).apply{
            id=View.generateViewId();isFocusable=true;isFocusableInTouchMode=true;isClickable=true
            contentDescription=t
            fun control(f:Boolean)=android.graphics.drawable.GradientDrawable().apply{
                val modern=appearance==UniverseAppearance.GRAPHITE || appearance==UniverseAppearance.AURORA
                setColor(if(modern){if(f)0xff24425a.toInt() else 0xaa152134.toInt()}else if(f)accent else 0x44182438)
                if(modern){cornerRadius=18f;setStroke(if(f)4 else 2,if(f)accent else 0xff344253.toInt())}
            }
            if(appearance==UniverseAppearance.GRAPHITE || appearance==UniverseAppearance.AURORA)setPadding(18,0,18,0)
            background=control(false)
            setOnFocusChangeListener{_,f->background=control(f)}
            setOnClickListener{action()}
        }
    }
    private fun header(s:Stage) {
        if(harak){
            val adapter=UniverseScreen(context).apply{model=this@UniverseSceneHost.model;theme="harak";page="browse";navigate={this@UniverseSceneHost.navigate(it)}}
            Harak.chrome(s,adapter,model.title,if(model.entries.firstOrNull()?.kind=="live")1 else if(model.entries.firstOrNull()?.kind=="series")3 else 2)
        } else if(atlas)Atlas.heading(s,model.title,"أطلس  /  مكتبة المشاهدة",leftFirst=model.detail!=null)
        else{label(s,"Alaa Player3",120,30,550,75,42f).setTextColor(accent);label(s,model.title,800,30,1072,75,43f)}
        BackButton.add(s,accent){navigate(UniverseAction.BACK)}
    }
    private fun artwork(s:Stage,e:UniverseEntry,x:Int,y:Int,w:Int,h:Int) {
        val image=ImageView(context).apply{scaleType=ImageView.ScaleType.FIT_CENTER;isFocusable=false;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO}
        s.put(image,x,y,w,h);loadUniverseArtwork(e,image)
    }
    private val mediaOrder=MediaOrder(context.getSharedPreferences("universe-scene-order",Context.MODE_PRIVATE))
    private var moving:MediaMove?=null
    private var movingCategories=false
    private var savingOrder=false
    private var searchDialog:android.app.AlertDialog?=null
    private var searchList:android.widget.ListView?=null
    private var searchMatches=emptyList<UniverseEntry>()
    private fun orderScope(categories:Boolean)=listOf(model.orderScope,model.title,if(categories)"categories" else "entries",if(categories)"" else model.categories.firstOrNull{it.selected}?.id.orEmpty())
    private fun availableIds(categories:Boolean)=if(categories)model.categories.map{it.id}else model.entries.map{it.id}
    private fun orderedIds(categories:Boolean):List<String> {
        val available=availableIds(categories)
        val move=moving
        return if(move!=null && movingCategories==categories)move.ids(available) else mediaOrder.ids(orderScope(categories),available)
    }
    private fun orderedCategories():List<UniverseCategory>{val byId=model.categories.associateBy{it.id};return orderedIds(true).mapNotNull{byId[it]}}
    private fun orderedEntries():List<UniverseEntry>{val byId=model.entries.associateBy{it.id};return orderedIds(false).mapNotNull{byId[it]}}
    private fun dialogContext()=UniverseDialogContext(context,accent)
    private fun options(id:String,categories:Boolean) {
        if(moving!=null || savingOrder)return
        val entry=if(categories)null else model.entries.firstOrNull{it.id==id}
        val category=if(categories)model.categories.firstOrNull{it.id==id}else null
        val choices=mutableListOf("نقل")
        if(entry?.onFavorite!=null)choices+=if(entry.favorite)"احذف من المفضلة" else "أضف إلى المفضلة"
        if(category?.onHide!=null)choices+="إخفاء"
        PremiumDialogs.builder(dialogContext()).setTitle("خيارات العنصر").setItems(choices.toTypedArray()){_,which->
            when(which){
                0->{movingCategories=categories;moving=MediaMove(orderScope(categories),id,orderedIds(categories));renderMove()}
                else->{if(categories)model.categories.firstOrNull{it.id==id}?.onHide?.invoke() else model.entries.firstOrNull{it.id==id}?.onFavorite?.invoke()}
            }
        }.setNegativeButton("إغلاق",null).show()
    }
    private fun cancelMove(){moving=null;savingOrder=false}
    private fun renderMove(){
        val move=moving?:return
        val at=orderedIds(movingCategories).indexOf(move.id)
        if(at>=0){if(movingCategories)categoryOffset=at else {val live=model.entries.firstOrNull()?.kind=="live";val page=if(live){if(atlas)10 else if(harak)8 else 12}else 10;offset=(at/page)*page}}
        render()
        findViewWithTag<View>((if(movingCategories)"cat-" else "entry-")+move.id)?.requestFocus()
    }
    private fun finishMove(){
        val move=moving?:return
        if(savingOrder)return
        savingOrder=true
        val ids=move.ids(availableIds(movingCategories))
        orderWriter.execute{
            val saved=runCatching{mediaOrder.save(move.scope,ids)}.getOrDefault(false)
            post{if(moving===move){savingOrder=false;if(saved)moving=null else PremiumDialogs.toast(dialogContext(),"ما قدرنا نحفظ الترتيب. حاول مرة أخرى.");render()}}
        }
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean {
        val move=moving
        if(move!=null){
            if(event.action==KeyEvent.ACTION_DOWN && !savingOrder){
                when(event.keyCode){
                    KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_ESCAPE->{cancelMove();render()}
                    KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER->if(event.repeatCount==0)finishMove()
                    KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_LEFT->{move.move(-1,availableIds(movingCategories));renderMove()}
                    KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT->{move.move(1,availableIds(movingCategories));renderMove()}
                }
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    private fun showSort(){
        val values=model.sorts
        if(values.isEmpty())return
        PremiumDialogs.builder(dialogContext()).setTitle("ترتيب العرض").setItems(values.map{it.label}.toTypedArray()){_,which->
            val value=model.sorts.getOrNull(which)?:return@setItems
            if(value.available)value.action() else PremiumDialogs.toast(dialogContext(),"المصدر ما بيوفر بيانات لهالترتيب")
        }.setNegativeButton("إغلاق",null).show()
    }
    private fun updateSearchResults(){
        val list=searchList?:return
        searchMatches=model.entries
        list.adapter=android.widget.ArrayAdapter(context,android.R.layout.simple_list_item_1,searchMatches.map{(if(it.kind=="live")"قناة" else if(it.kind=="movie")"فيلم" else "مسلسل")+"  ·  "+it.name})
    }
    private fun showQuickSearch(){
        val search=model.search?:return navigate(UniverseAction.SEARCH)
        if(searchDialog?.isShowing==true)return
        val c=dialogContext()
        val originalQuery=search.query
        val edit=android.widget.EditText(c).apply{hint="ابحث عن قناة أو فيلم أو مسلسل";inputType=android.text.InputType.TYPE_CLASS_TEXT;setSingleLine(true);setText(search.query);setPadding(PremiumDialogs.dp(c,18),PremiumDialogs.dp(c,12),PremiumDialogs.dp(c,18),PremiumDialogs.dp(c,12))}
        val list=android.widget.ListView(c).apply{isFocusable=true;isFocusableInTouchMode=true;dividerHeight=1}
        val box=android.widget.LinearLayout(c).apply{orientation=android.widget.LinearLayout.VERTICAL;setPadding(PremiumDialogs.dp(c,18),0,PremiumDialogs.dp(c,18),PremiumDialogs.dp(c,8));addView(edit,android.widget.LinearLayout.LayoutParams(-1,PremiumDialogs.dp(c,60)));addView(list,android.widget.LinearLayout.LayoutParams(-1,PremiumDialogs.dp(c,440)))}
        val dialog=PremiumDialogs.builder(c).setTitle("بحث سريع").setView(box).setNegativeButton("إغلاق",null).create()
        searchDialog=dialog;searchList=list;updateSearchResults()
        var pending:Runnable?=null
        edit.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun afterTextChanged(s:android.text.Editable?){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){pending?.let{removeCallbacks(it)};val query=s?.toString().orEmpty();pending=Runnable{model.search?.onQuery?.invoke(query)};postDelayed(pending!!,120)}
        })
        list.setOnItemClickListener{_,_,position,_->val result=searchMatches.getOrNull(position);dialog.dismiss();result?.action?.invoke()}
        dialog.setOnDismissListener{pending?.let{removeCallbacks(it)};searchDialog=null;searchList=null;searchMatches=emptyList();model.search?.onQuery?.invoke(originalQuery)}
        dialog.show();dialog.window?.decorView?.layoutDirection=View.LAYOUT_DIRECTION_LTR
    }
    override fun onDetachedFromWindow(){searchDialog?.dismiss();searchDialog=null;searchList=null;cancelMove();super.onDetachedFromWindow()}
    private companion object {
        val orderWriter=java.util.concurrent.Executors.newSingleThreadExecutor()
    }
    private fun renderBrowse(s:Stage) {
        header(s)
        val browseCategories=orderedCategories()
        val browseEntries=orderedEntries()
        val live=browseEntries.firstOrNull()?.kind=="live" || model.title=="البث المباشر"
        val catPage=if(atlas)9 else if(harak)8 else 10
        val page=if(live){if(atlas)10 else if(harak)8 else 12}else 10
        categoryOffset=categoryOffset.coerceIn(0,maxOf(0,browseCategories.size-catPage))
        offset=offset.coerceIn(0,maxOf(0,browseEntries.size-1))
        if(atlas){
            Atlas.block(s,Atlas.CATEGORY_X-11,207,Atlas.CATEGORY_W+22,765,Atlas.panel,25f,Atlas.line)
            Atlas.section(s,"الفئات",Atlas.CATEGORY_X,169,Atlas.CATEGORY_W)
            Atlas.section(s,if(live)"دليل القنوات" else "رف المشاهدة",if(live)Atlas.LIVE_X else 464,169,if(live)Atlas.LIVE_W else 560)
        }
        if(atlas){
            Atlas.row(s,"بحث سريع",1184,169,220,42,23f){showQuickSearch()}.tag="atlas-quick-search"
            if(!live)Atlas.row(s,model.sortLabel,1424,169,310,42,23f){showSort()}.tag="atlas-sort"
        }
        if(moving!=null)label(s,"نقل  ·  الأسهم للترتيب  ·  موافق للحفظ  ·  رجوع للإلغاء",460,1010,1350,48,24f)
        val cats=browseCategories.drop(categoryOffset).take(catPage).mapIndexed{i,c->
            val x=if(atlas)Atlas.CATEGORY_X else if(harak)348 else 30
            val y=if(atlas)215+i*84 else if(harak)160+i*98 else 160+i*76
            val w=if(atlas)Atlas.CATEGORY_W else if(harak)360 else 430
            val choose={ offset=0;model.categories.firstOrNull{it.id==c.id}?.action?.invoke();Unit }
            val v=if(atlas)Atlas.row(s,c.name,x,y,w,75,selected=c.selected,leftText=true,action=choose)else button(s,c.name,x,y,w,if(harak)86 else 70){
                offset=0;model.categories.firstOrNull{it.id==c.id}?.action?.invoke()
            };v.tag="cat-${c.id}"
            v.setOnLongClickListener{options(c.id,true);true}
            if(atlas){
                v.isSelected=c.selected
                val ordinal=Atlas.label(s,(categoryOffset+i+1).toString().padStart(2,'0'),x+w-85,y+17,64,41,23f,Atlas.muted)
                ordinal.gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
                val originalFocus=v.onFocusChangeListener
                v.onFocusChangeListener=View.OnFocusChangeListener{view,focused->originalFocus?.onFocusChange(view,focused);ordinal.setTextColor(if(focused)Atlas.ink else Atlas.muted)}
            }
            v.setOnKeyListener{_,key,event->
                if(event.action!=KeyEvent.ACTION_DOWN)false
                else if(key==KeyEvent.KEYCODE_DPAD_DOWN && i==catPage-1 && categoryOffset+catPage<browseCategories.size){categoryOffset++;render();true}
                else if(key==KeyEvent.KEYCODE_DPAD_UP && i==0 && categoryOffset>0){categoryOffset--;render();true}else false
            };v
        }
        val items=browseEntries.drop(offset).take(page)
        val cards=items.mapIndexed{i,e->
            val x=if(atlas){if(live)Atlas.LIVE_X else 464+(i%5)*286}else if(harak){if(live)738 else 738+(i%5)*231}else if(live)490 else 500+(i%5)*274
            val y=if(atlas){if(live)215+i*76 else 215+(i/5)*383}else if(harak){if(live)160+i*100 else 160+(i/5)*344}else if(live)160+i*66 else 160+(i/5)*390
            val w=if(atlas){if(live)Atlas.LIVE_W else 258}else if(harak){if(live)520 else 205}else if(live){if(appearance==UniverseAppearance.GRAPHITE || appearance==UniverseAppearance.AURORA)542 else 470} else 253
            val h=if(atlas){if(live)68 else 356}else if(harak){if(live)88 else 310}else if(live)60 else 370
            val v=button(s,if(live)e.name else "",x,y,w,h){model.entries.firstOrNull{it.id==e.id}?.action?.invoke()};v.tag="entry-${e.id}";v.contentDescription=e.name
            if(!live){
                val imageH=if(atlas)240 else if(harak)240 else 295
                val imageX=if(atlas)49 else if(harak)23 else 28
                val imageW=if(atlas || harak)160 else 197
                if(atlas)Atlas.poster(s,e.kind,offset+i,x+49,y+9,160,240)
                artwork(s,e,x+imageX,y+if(atlas)9 else 5,imageW,imageH)
                label(s,e.name,x+if(atlas)16 else 12,y+if(atlas)265 else if(harak)246 else 310,w-if(atlas)32 else 24,52,if(atlas)28f else if(harak)18f else 24f).apply{maxLines=2;gravity=if(atlas)Gravity.LEFT or Gravity.CENTER_VERTICAL else Gravity.CENTER}
                if(atlas)Atlas.label(s,if(e.kind=="movie")"فيلم" else "مسلسل",x+16,y+318,w-32,28,19f,Atlas.muted)
            }else if(atlas){val badge=Atlas.channelBadge(s,v,e,x,y,w,h,startInset=88);loadUniverseArtwork(e,badge)}else{
                artwork(s,e,x+14,y+(h-44)/2,44,44)
                v.addOnLayoutChangeListener{row,_,t,_,b,_,ot,_,ob->if(b-t!=ob-ot){val scale=(b-t).toFloat()/h;row.setPadding((74*scale).toInt(),0,(18*scale).toInt(),0)}}
            }
            v.setOnLongClickListener{options(e.id,false);true}
            if(atlas && live){Atlas.label(s,(offset+i+1).toString().padStart(2,'0'),x+w-108,y+18,87,32,21f,Atlas.muted).apply{gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL}}
            v.setOnKeyListener{_,key,event->
                val step=if(live)1 else 5
                if(event.action!=KeyEvent.ACTION_DOWN)false
                else if(key==KeyEvent.KEYCODE_DPAD_DOWN && i>=items.size-step){nextPage(page);true}
                else if(key==KeyEvent.KEYCODE_DPAD_UP && i<step && offset>0){offset=maxOf(0,offset-page);render();true}else false
            };v
        }
        cats.forEach{it.nextFocusRightId=cards.firstOrNull()?.id?:it.id}
        cards.forEachIndexed{i,v->
            val step=if(live)1 else 5
            v.nextFocusLeftId=if(i%step==0)cats.firstOrNull()?.id?:v.id else cards[i-1].id
            v.nextFocusRightId=if(live)v.id else cards.getOrNull(i+1)?.id?:v.id
            v.nextFocusUpId=cards.getOrNull(i-step)?.id?:v.id
            v.nextFocusDownId=cards.getOrNull(i+step)?.id?:v.id
        }
        if(live){
            val rect=universeLiveVideoRect(appearance)
            val controls=mutableListOf<TextView>()
            if(atlas){
                Atlas.section(s,"معاينة القناة",1019,169,847)
                Atlas.block(s,1019,215,847,760,Atlas.panel,27f,Atlas.line)
                if(model.preview==null){
                    Atlas.block(s,1041,237,803,451,0xff101426.toInt(),18f,Atlas.line)
                    Atlas.block(s,1150,363,104,104,0xff2b2449.toInt(),52f)
                    Atlas.icon(s,com.streamvault.core.ui.R.drawable.ic_live_tv,1175,387,54)
                    Atlas.label(s,"اختر قناة لبدء المعاينة",1069,488,747,50,34f,Atlas.fg,true).gravity=Gravity.CENTER
                }
                Atlas.chip(s,if(model.preview==null)"بانتظار الاختيار" else "قيد التشغيل",1051,711,183,41)
                Atlas.label(s,model.preview?.name ?: "لا توجد قناة قيد التشغيل",1042,758,795,55,37f,Atlas.fg,true,right=false)
                model.actions.forEachIndexed{i,a->
                    val x=if(i==0)1038 else 1599
                    controls+=Atlas.row(s,a.name,x,834,if(i==0)259 else 245,70,26f,leftText=true){model.actions.firstOrNull{it.id==a.id}?.action?.invoke()}
                }
                Atlas.label(s,model.previewStatus.orEmpty(),1042,918,795,46,23f,Atlas.muted,right=false)
            }else{
                if(model.preview==null)label(s,"اختر قناة لبدء المشاهدة",rect.x+20,rect.y,rect.w-40,rect.h,30f).apply{
                    gravity=Gravity.CENTER;setTextColor(0xffb3c5db.toInt());setBackgroundColor(0xff121c2a.toInt())
                }
                label(s,model.preview?.name ?: "معاينة البث",rect.x,if(harak)515 else 680,rect.w,90,35f)
                model.actions.forEachIndexed{i,a->
                    controls+=button(s,a.name,rect.x,if(harak){if(i==0)620 else 718}else if(i==0)800 else 890,if(harak){if(i==0)260 else 588}else 360,if(i==0)72 else 64){model.actions.firstOrNull{it.id==a.id}?.action?.invoke()}
                }
                label(s,model.previewStatus.orEmpty(),rect.x,if(harak)820 else 968,rect.w,46,23f)
            }
            controls.forEachIndexed{i,v->v.nextFocusLeftId=cards.firstOrNull()?.id?:v.id;v.nextFocusUpId=controls.getOrNull(i-1)?.id?:v.id;v.nextFocusDownId=controls.getOrNull(i+1)?.id?:v.id}
            controls.firstOrNull()?.let{fullscreen->cards.forEach{it.nextFocusRightId=fullscreen.id}}
        }

        if(items.isEmpty())label(s,model.error ?: if(model.loading)"جارٍ تحميل المكتبة…" else "لا يوجد محتوى في هذه الفئة",if(harak)738 else if(atlas)464 else 520,380,if(atlas)1397 else 1100,100,32f)
        label(s,"${if(items.isEmpty())0 else offset+1} / ${browseEntries.size}",if(harak)738 else if(atlas)54 else 490,1015,650,45,24f)
        if(offset+page<browseEntries.size || model.hasMore)button(s,"المزيد",if(atlas)1100 else 1490,1000,330,64){nextPage(page)}
        if(offset>0)button(s,"السابق",if(atlas)740 else 1140,1000,330,64){offset=maxOf(0,offset-page);render()}
        s.swipe={x,_,dx,dy->
            val physicalCategory=if(atlas)x<460 else x<if(harak)730 else 480
            val forward=if(kotlin.math.abs(dy)>=kotlin.math.abs(dx))dy<0 else dx<0
            if(physicalCategory){categoryOffset=(categoryOffset+if(forward)catPage else -catPage).coerceIn(0,maxOf(0,browseCategories.size-catPage));render()}
            else if(forward)nextPage(page) else{offset=maxOf(0,offset-page);render()}
        }
        (cards.firstOrNull()?:cats.firstOrNull())?.requestFocus()
    }
    private fun nextPage(page:Int) {
        if(offset+page<model.entries.size){offset+=page;render()}
        else if(model.hasMore)model.onLoadMore()
    }
    private fun renderSettings(s:Stage) {
        val themes=model.categories
        val tools=model.actions
        val rows:List<TextView>
        val controls:List<TextView>
        if(atlas) {
            header(s)
            Atlas.section(s,"المظهر",54,187,846,60)
            Atlas.section(s,"المصدر والتطبيق",958,187,908,60)
            Atlas.block(s,41,251,872,460,Atlas.panel,25f,Atlas.line)
            Atlas.block(s,41,727,872,264,Atlas.panel,28f,Atlas.line)
            Atlas.block(s,945,251,934,814,Atlas.panel,25f,Atlas.line)
            Atlas.chip(s,"ATLAS",745,750,138,43)
            Atlas.icon(s,com.streamvault.core.ui.R.drawable.ic_settings,98,760,58)
            Atlas.label(s,themes.firstOrNull{it.selected}?.name.orEmpty(),157,754,555,68,50f,Atlas.fg,true,false)
            Atlas.label(s,"الثيم النشط",157,825,620,48,29f,Atlas.mint,true,false)
            Atlas.label(s,"واجهة عربية للريموت واللمس",68,886,733,55,31f,Atlas.muted,false,false)
            rows=themes.mapIndexed{i,t->Atlas.row(s,t.name,54,267+i*65,846,56,28f,t.selected,true){model.categories.firstOrNull{it.id==t.id}?.action?.invoke()}}
            controls=tools.mapIndexed{i,t->Atlas.row(s,t.name,958,262+i*76,908,64,30f,leftText=true){model.actions.firstOrNull{it.id==t.id}?.action?.invoke()}}
        } else if(harak) {
            header(s)
            Harak.label(s,model.title,348,120,1100,64,44f,true)
            Harak.label(s,"الثيم النشط  ·  "+themes.firstOrNull{it.selected}?.name.orEmpty(),348,192,1100,40,24f,false,Harak.GOLD)
            rows=themes.mapIndexed{i,t->Harak.button(s,t.name,348,260+i*72,700,62,26f,primary=t.selected){model.categories.firstOrNull{it.id==t.id}?.action?.invoke()}}
            controls=tools.mapIndexed{i,t->Harak.button(s,t.name,1080,260+i*80,720,62,26f){model.actions.firstOrNull{it.id==t.id}?.action?.invoke()}}
        } else {
            BackButton.add(s,accent){navigate(UniverseAction.BACK)}
            label(s,model.title,100,80,1100,100,56f)
            fun paint(v:TextView,f:Boolean,selected:Boolean) {
                v.background=android.graphics.drawable.GradientDrawable().apply {
                    setColor(if(f)0xff253246.toInt() else 0xff151d2c.toInt());cornerRadius=18f
                    setStroke(2,if(f||selected)accent else 0xff384151.toInt())
                }
            }
            rows=themes.mapIndexed{i,t->button(s,t.name,100,230+i*115,1100,100){model.categories.firstOrNull{it.id==t.id}?.action?.invoke()}.apply{
                isSelected=t.selected;setPadding(20,0,20,0);paint(this,false,isSelected)
                setOnFocusChangeListener{_,f->paint(this,f,isSelected)}
            }}
            controls=tools.mapIndexed{i,t->button(s,t.name,1240,230+i*115,570,100){model.actions.firstOrNull{it.id==t.id}?.action?.invoke()}.apply{
                setPadding(20,0,20,0);paint(this,false,false);setOnFocusChangeListener{_,f->paint(this,f,false)}
            }}
        }
        val back=s.findViewWithTag<View>("universe-back")
        rows.forEachIndexed{i,v->v.tag="theme-${themes[i].id}";v.nextFocusUpId=rows.getOrNull(i-1)?.id?:back?.id?:v.id;v.nextFocusDownId=rows.getOrNull(i+1)?.id?:v.id;v.nextFocusRightId=controls.firstOrNull()?.id?:v.id}
        controls.forEachIndexed{i,v->v.tag="settings-${tools[i].id}";v.nextFocusLeftId=rows.firstOrNull{it.isSelected}?.id?:rows.firstOrNull()?.id?:v.id;v.nextFocusUpId=controls.getOrNull(i-1)?.id?:back?.id?:v.id;v.nextFocusDownId=controls.getOrNull(i+1)?.id?:v.id}
        (rows.getOrNull(themes.indexOfFirst{it.selected})?:rows.firstOrNull()?:controls.firstOrNull())?.requestFocus()
    }
    private fun renderEpisodes(s:Stage) {
        val series=model.detail?:return
        header(s)
        if(harak) {
            label(s,series.name,624,172,1200,80,48f)
            label(s,series.plot,624,270,1200,85,24f).maxLines=2
            artwork(s,series,348,182,246,368)
        } else if(atlas)label(s,series.plot,130,169,1040,39,23f)
        val seasonPage=if(harak)5 else 10
        val episodePage=if(harak)6 else if(atlas)9 else 10
        categoryOffset=categoryOffset.coerceIn(0,maxOf(0,model.categories.size-seasonPage))
        offset=if(model.entries.isEmpty())0 else offset.coerceIn(0,((model.entries.size-1)/episodePage)*episodePage)
        val seasons=model.categories.drop(categoryOffset).take(seasonPage)
        val rows=seasons.mapIndexed{i,c->button(s,c.name,if(harak)348+i*304 else if(atlas)1370 else 80,if(harak)568 else if(atlas)252+i*76 else 180+i*76,if(harak)286 else 470,70){offset=0;model.categories.firstOrNull{it.id==c.id}?.action?.invoke()}.apply{
            tag="season-${c.id}";isSelected=c.selected
            setOnKeyListener{_,key,event->
                if(event.action!=KeyEvent.ACTION_DOWN)false
                else if(key==(if(harak)KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_DOWN)&&i==seasons.lastIndex&&categoryOffset+seasonPage<model.categories.size){categoryOffset++;render();true}
                else if(key==(if(harak)KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_UP)&&i==0&&categoryOffset>0){categoryOffset--;render();true}else false
            }
        }}
        val episodes=model.entries.drop(offset).take(episodePage)
        val cards=episodes.mapIndexed{i,e->button(s,e.name,if(harak)348+(i%2)*778 else if(atlas)90 else 620,if(harak)656+(i/2)*112 else if(atlas)252+i*76 else 180+i*76,if(harak)750 else 1210,if(harak)100 else 70){model.entries.firstOrNull{it.id==e.id}?.action?.invoke()}.apply{
            tag="episode-${e.id}"
            setOnKeyListener{_,key,event->
                val columns=if(harak)2 else 1
                if(event.action!=KeyEvent.ACTION_DOWN)false
                else if(key==KeyEvent.KEYCODE_DPAD_DOWN&&i>=episodes.size-columns&&offset+episodePage<model.entries.size){offset+=episodePage;render();true}
                else if(key==KeyEvent.KEYCODE_DPAD_UP&&i<columns&&offset>0){offset=maxOf(0,offset-episodePage);render();true}else false
            }
        }}
        rows.forEachIndexed{i,v->
            v.nextFocusDownId=if(harak)cards.firstOrNull()?.id?:v.id else rows.getOrNull(i+1)?.id?:v.id
            v.nextFocusUpId=if(harak)s.findViewWithTag<View>("universe-back")?.id?:v.id else rows.getOrNull(i-1)?.id?:v.id
            if(atlas)v.nextFocusLeftId=cards.firstOrNull()?.id?:v.id else v.nextFocusRightId=cards.firstOrNull()?.id?:v.id
        }
        cards.forEachIndexed{i,v->
            val step=if(harak)2 else 1
            v.nextFocusUpId=cards.getOrNull(i-step)?.id?:rows.firstOrNull()?.id?:v.id
            v.nextFocusDownId=cards.getOrNull(i+step)?.id?:v.id
            if(atlas)v.nextFocusRightId=rows.firstOrNull()?.id?:v.id else v.nextFocusLeftId=if(harak&&i%2==1)cards[i-1].id else rows.firstOrNull()?.id?:v.id
            if(harak&&i%2==0)v.nextFocusRightId=cards.getOrNull(i+1)?.id?:v.id
        }
        if(cards.isEmpty())label(s,model.error?:if(model.loading)"جارٍ تحميل المواسم والحلقات…" else "لا توجد حلقات في هذا المصدر",if(harak)624 else 100,380,if(harak)1200 else 1700,100,38f)
        s.swipe={x,y,dx,dy->
            val forward=if(kotlin.math.abs(dy)>=kotlin.math.abs(dx))dy<0 else dx<0
            if(if(harak)y<650 else if(atlas)x>1340 else x<600)categoryOffset=(categoryOffset+if(forward)seasonPage else -seasonPage).coerceIn(0,maxOf(0,model.categories.size-seasonPage))
            else offset=(offset+if(forward)episodePage else -episodePage).coerceIn(0,maxOf(0,((model.entries.size-1).coerceAtLeast(0)/episodePage)*episodePage))
            render()
        }
        (cards.firstOrNull()?:rows.firstOrNull())?.requestFocus()
    }
    private fun renderDetail(s:Stage) {
        val e=model.detail?:return
        header(s)
        val posterX=if(atlas)1305 else if(harak)350 else 85
        val textX=if(atlas)75 else if(harak)650 else 720
        val imageX=posterX+if(harak)0 else 58
        val imageY=if(harak)184 else 205
        val imageW=if(harak)242 else 413
        val imageH=if(harak)364 else 620
        label(s,e.name,imageX,imageY,imageW,imageH,if(harak)29f else 43f).apply{gravity=Gravity.CENTER;maxLines=5;setBackgroundColor(if(atlas)Atlas.panel else 0xff14243a.toInt())}
        artwork(s,e,imageX,imageY,imageW,imageH)
        if(harak)Harak.label(s,e.name,650,182,1170,90,48f,true)
        if(atlas)Atlas.label(s,e.name,75,176,1130,82,52f,Atlas.fg,true,false)
        label(s,e.plot,textX,if(harak)310 else if(atlas)286 else 220,1100,if(harak)280 else 400,if(harak)26f else 33f).apply{maxLines=8;gravity=Gravity.TOP or Gravity.LEFT}
        label(s,e.metadata,textX,if(atlas)704 else 630,1100,44,25f)
        val hasStartOver=atlas && model.actions.any{it.id=="start-over"}
        val actions=model.actions.mapIndexed{i,a->
            val x=when{a.id=="start-over"->560;i==0->textX;atlas && hasStartOver->920;atlas->585;harak->1160;else->1230}
            val w=when{a.id=="start-over"->335;i==0 && hasStartOver->470;i==0->480;atlas && hasStartOver->450;else->570}
            button(s,a.name,x,if(harak)670 else 800,w,90){model.actions.firstOrNull{it.id==a.id}?.action?.invoke()}
        }
        actions.forEachIndexed{i,v->v.nextFocusLeftId=actions.getOrNull(i-1)?.id?:v.id;v.nextFocusRightId=actions.getOrNull(i+1)?.id?:v.id}
        actions.firstOrNull()?.requestFocus()
    }
}

internal object BackButton {
    fun add(stage:Stage,accent:Int,action:()->Unit):View {
        val v=object:View(stage.context){
            private val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas:android.graphics.Canvas){
                paint.color=if(hasFocus())accent else Color.WHITE;paint.style=android.graphics.Paint.Style.STROKE;paint.strokeWidth=width*.045f
                canvas.drawLine(width*.65f,height*.24f,width*.35f,height*.5f,paint)
                canvas.drawLine(width*.35f,height*.5f,width*.65f,height*.76f,paint)
                if(hasFocus())canvas.drawRoundRect(2f,2f,width-2f,height-2f,12f,12f,paint)
            }
        }.apply{id=View.generateViewId();tag="universe-back";contentDescription="رجوع";isFocusable=true;isClickable=true;setOnClickListener{action()};setOnFocusChangeListener{_,_->invalidate()}}
        stage.put(v,24,24,74,74);return v
    }
}

internal data class UniverseVideoRect(val x:Int,val y:Int,val w:Int,val h:Int)
internal fun universeLiveVideoRect(appearance:UniverseAppearance):UniverseVideoRect = when(appearance){
    UniverseAppearance.ATLAS -> UniverseVideoRect(1040,236,805,453)
    UniverseAppearance.HARAK -> UniverseVideoRect(1288,160,588,(588*9+8)/16)
    UniverseAppearance.GRAPHITE,UniverseAppearance.AURORA -> UniverseVideoRect(1064,160,808,(808*9+8)/16)
    else -> UniverseVideoRect(990,160,882,(882*9+8)/16)
}
