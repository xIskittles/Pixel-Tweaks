package dev.pixelmods.dexflow;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static dev.pixelmods.dexflow.CompilerService.*;

public final class MainActivity extends Activity {
    private static final int BG=0xff101116, PANEL=0xff1d1e26, LIGHT=0xfff3f1ff,
            DIM=0xffb5b4c6, ACCENT=0xffc7baff, INK=0xff211747;
    private static class App {
        String name, pkg;
        boolean system;
        ApplicationInfo info;
    }
    private final List<App> apps = new ArrayList<>(), shown = new ArrayList<>();
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private final TextView[] chips = new TextView[3];
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView title, percent, stats, details, action, select, count;
    private TextView auto;
    private EditText search;
    private ProgressBar bar;
    private ListView list;
    private int filter;
    private boolean loading = true;
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private GradientDrawable box(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius)); d.setColor(color); return d;
    }
    private LinearLayout group(boolean vertical) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL); return l;
    }
    private TextView label(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        t.setTypeface(Typeface.create(Typeface.SANS_SERIF,bold ? 600 : 400,false));
        t.setGravity(Gravity.CENTER_VERTICAL); return t;
    }
    private void add(LinearLayout parent, View v, int height, int margin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,dp(height));
        lp.topMargin = dp(margin); parent.addView(v,lp);
    }
    private final Runnable tick = new Runnable() {
        public void run() { render(); ui.postDelayed(this,350); }
    };
    @Override protected void onResume() { super.onResume(); tick.run(); }
    @Override protected void onPause() { ui.removeCallbacks(tick); super.onPause(); }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = group(true);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            Insets i=insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(dp(18)+i.left,i.top+dp(6),dp(18)+i.right,i.bottom+dp(10));
            return insets;
        });
        setContentView(root);
        LinearLayout header = group(false);
        header.addView(label("DexFlow",30,LIGHT,true),new LinearLayout.LayoutParams(0,-1,1));
        auto = label("",14,ACCENT,true);
        auto.setPadding(dp(9),0,dp(9),0);
        auto.setBackground(box(PANEL,18));
        auto.setOnClickListener(v -> configureAuto());
        header.addView(auto,-2,dp(36));
        showAuto();
        TextView log = label("Отчёт",15,ACCENT,true);
        log.setPadding(dp(12),0,dp(6),0);
        log.setOnClickListener(v -> {
            String result;
            synchronized(report) { result = String.join("\n\n",report); }
            new AlertDialog.Builder(this).setTitle("Отчёт ART")
                    .setMessage(result.isEmpty() ? "Нет завершённых операций" : result)
                    .setPositiveButton("Закрыть",null).show();
        });
        header.addView(log,-2,-1); add(root,header,56,0);
        LinearLayout card = group(true);
        card.setBackground(box(0xff29243e,22));
        card.setPadding(dp(17),0,dp(17),0);
        LinearLayout top = group(false);
        title = label("",15,LIGHT,true);
        top.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        percent = label("",24,ACCENT,true);
        top.addView(percent,-2,-1); add(card,top,36,0);
        bar = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        add(card,bar,12,3);
        stats = label("",13,LIGHT,false); add(card,stats,24,4);
        details = label("",12,DIM,false); details.setSingleLine(); details.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        add(card,details,21,0); add(root,card,124,8);
        search = new EditText(this);
        search.setSingleLine(); search.setHint("Название или пакет"); search.setHintTextColor(DIM);
        search.setTextColor(LIGHT); search.setTextSize(15); search.setBackground(box(PANEL,18));
        search.setPadding(dp(16),0,dp(14),0); add(root,search,48,16);
        LinearLayout filters = group(false);
        String[] names={"Все","Мои","Системные"};
        for (int i=0;i<3;i++) {
            int id=i;
            TextView t=chips[i]=label(names[i],14,LIGHT,true);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v->{ filter=id; update(); });
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,i==2 ? 1.4f : 1);
            if(i>0) lp.leftMargin=dp(7);
            filters.addView(t,lp);
        }
        add(root,filters,39,12);
        LinearLayout head = group(false);
        count=label("Загрузка…",13,DIM,false);
        head.addView(count,new LinearLayout.LayoutParams(0,-1,1));
        select=label("Выбрать все",14,ACCENT,true);
        select.setOnClickListener(v->{
            if (running) return;
            boolean clear = allShown();
            for(App a:shown) if(clear) selected.remove(a.pkg); else selected.add(a.pkg);
            update();
        });
        head.addView(select,-2,-1); add(root,head,45,2);
        list = new ListView(this); list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent,v,i,id)->{
            if(running) return;
            String pkg=shown.get(i).pkg;
            if(!selected.add(pkg)) selected.remove(pkg);
            adapter.notifyDataSetChanged(); render();
        });
        root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        action=label("",16,INK,true); action.setGravity(Gravity.CENTER);
        action.setBackground(box(ACCENT,26));
        action.setOnClickListener(v->startOrStop());
        add(root,action,54,10);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int a,int b,int c) {}
            public void onTextChanged(CharSequence s,int a,int b,int c) {update();}
            public void afterTextChanged(Editable s) {}
        });
        if(saved!=null) {
            filter=saved.getInt("filter");
            selected.addAll(saved.getStringArrayList("selected"));
            search.setText(saved.getString("query"));
        }
        update();
        new Thread(()->{
            PackageManager pm=getPackageManager();
            List<App> loaded=new ArrayList<>();
            for(ApplicationInfo info:pm.getInstalledApplications(0)) {
                App a=new App(); a.info=info; a.pkg=info.packageName;
                a.system=(info.flags & ApplicationInfo.FLAG_SYSTEM)!=0;
                try { a.name=info.loadLabel(pm).toString(); } catch(RuntimeException e) { a.name=a.pkg; }
                loaded.add(a);
            }
            loaded.sort(Comparator.comparing(a -> a.name,String.CASE_INSENSITIVE_ORDER));
            runOnUiThread(()->{ apps.addAll(loaded); loading=false; update(); });
        },"packages").start();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putStringArrayList("selected",new ArrayList<>(selected));
        out.putInt("filter",filter); out.putString("query",search.getText().toString());
    }

    private boolean allShown() {
        if (shown.isEmpty()) return false;
        for(App a:shown) if(!selected.contains(a.pkg)) return false;
        return true;
    }

    private void update() {
        for(int i=0;i<3;i++) {
            chips[i].setBackground(box(i==filter?ACCENT:PANEL,20));
            chips[i].setTextColor(i==filter?INK:DIM);
        }
        String term=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for(App a:apps) if ((filter==0 || (filter==2)==a.system) &&
                (a.name+" "+a.pkg).toLowerCase(Locale.ROOT).contains(term)) shown.add(a);
        adapter.notifyDataSetChanged();
        list.setSelection(0); render();
    }

    private void render() {
        int n=total, d=done;
        title.setText(running && cancel ? "Останавливаем…" : running && automatic ? "Автокомпиляция" : status);
        percent.setText((n==0 ? 0 : d*100/n)+"%");
        bar.setMax(Math.max(1,n)); bar.setProgress(d);
        stats.setText("Обработано "+d+" / "+n+"    ·    Speed "+speed);
        details.setText(running ? current : n==0 ? "ART   /   speed    ·    Нужен root" :
                "Пропуск или другой режим "+skipped+"    ·    Ошибки "+errors);
        if(!loading) count.setText("Найдено "+shown.size()+"   ·   Выбрано "+selected.size());
        select.setText(allShown() ? "Снять выбор" : "Выбрать все");
        select.setEnabled(!running && !shown.isEmpty());
        action.setText(running ? "Остановить после пакета" :
                selected.isEmpty() ? "Выберите приложения" : "Оптимизировать  ·  "+selected.size());
        action.setEnabled(running ? !cancel : !selected.isEmpty());
        action.setAlpha(action.isEnabled()?1f:.55f);
    }

    private void showAuto() {
        int n = AutoJob.packages(this).size();
        auto.setText(n == 0 ? "Авто · выкл" : "Авто · " + n);
    }

    private void configureAuto() {
        Set<String> saved = AutoJob.packages(this);
        Set<String> names = new TreeSet<>(selected);
        String info = "На зарядке примерно раз в 6 часов. Только новые и обновлённые версии. "
                + "Нужен постоянный root. Приложения не закрываются. ART подхватит код при новом запуске процесса.";
        if (!saved.isEmpty()) info += "\n\n" + AutoJob.last(this) + "\nВ расписании · " + saved.size();
        String[] options = saved.isEmpty()
                ? new String[]{"Сохранить выбор · " + names.size()}
                : new String[]{"Заменить список · " + names.size(), "Загрузить список для правки", "Отключить"};
        LinearLayout body = group(true);
        body.setPadding(dp(22),dp(10),dp(22),0);
        TextView description = label(info,14,DIM,false);
        description.setSingleLine(false);
        body.addView(description,-1,-2);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Автокомпиляция")
                .setView(body).setNegativeButton("Закрыть",null).create();
        for (int i=0;i<options.length;i++) {
            int option=i;
            TextView button=label(options[i],15,ACCENT,true);
            boolean enabled = option==2 || (!running && !loading && (option!=0 || !selected.isEmpty()));
            button.setEnabled(enabled);
            button.setAlpha(enabled ? 1f : .45f);
            button.setOnClickListener(v -> {
                dialog.dismiss();
                if (option==1) {
                    selected.clear();
                    for (App a:apps) if (saved.contains(a.pkg)) selected.add(a.pkg);
                    filter=0;
                    search.setText("");
                    apps.sort(Comparator.comparing((App a)->!selected.contains(a.pkg))
                            .thenComparing(a->a.name,String.CASE_INSENSITIVE_ORDER));
                    update();
                } else if (option==2) {
                    AutoJob.schedule(this,Collections.emptySet());
                    showAuto();
                } else {
                    new Thread(() -> {
                        boolean granted=false;
                        try {
                            java.lang.Process check = new ProcessBuilder("su","-c","id -u").start();
                            try (java.io.BufferedReader reader=new java.io.BufferedReader(
                                    new java.io.InputStreamReader(check.getInputStream()))) {
                                granted="0".equals(reader.readLine());
                            } finally { check.destroy(); }
                        } catch (java.io.IOException ignored) {}
                        boolean ok=granted;
                        runOnUiThread(() -> {
                            if (isDestroyed()) return;
                            String message = !ok ? "Нет доступа root" : AutoJob.schedule(this,names)
                                    ? "Расписание сохранено" : "Не удалось создать задание";
                            Toast.makeText(this,message,Toast.LENGTH_LONG).show();
                            showAuto();
                        });
                    },"dexflow-check").start();
                }
            });
            add(body,button,48,4);
        }
        dialog.show();
    }

    private void startOrStop() {
        if (running) { cancel=true; render(); return; }
        if (selected.isEmpty()) return;
        ArrayList<String> queue=new ArrayList<>(selected);
        new AlertDialog.Builder(this).setTitle("Компиляция ART")
                .setMessage("Пакетов в очереди "+queue.size()+". Режим speed требует root, времени и места на диске. Остановка при перегреве или остатке менее 2 ГБ. Прирост скорости зависит от приложения.")
                .setNegativeButton("Отмена",null).setPositiveButton("Начать",(dialog,which)->{
                    if (Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED)
                        requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1);
                    startForegroundService(new Intent(this,CompilerService.class).putStringArrayListExtra("packages",queue));
                }).show();
    }

    private final BaseAdapter adapter=new BaseAdapter() {
        public int getCount(){ return shown.size(); }
        public Object getItem(int i){ return shown.get(i); }
        public long getItemId(int i){ return i; }
        public View getView(int i, View convert, ViewGroup parent) {
            LinearLayout row=(LinearLayout)convert;
            if(row==null) {
                row=group(false); row.setPadding(dp(8),dp(9),dp(6),dp(9));
                ImageView image=new ImageView(MainActivity.this);
                row.addView(image,dp(40),dp(40));
                LinearLayout lines=group(true);
                lines.setPadding(dp(12),0,dp(8),0);
                for(int j=0;j<2;j++) {
                    TextView text=label("",j==0?15:12,j==0?LIGHT:DIM,j==0);
                    text.setSingleLine(); text.setEllipsize(TextUtils.TruncateAt.END);
                    lines.addView(text,-1,dp(j==0?24:19));
                }
                row.addView(lines,new LinearLayout.LayoutParams(0,-2,1));
                CheckBox check=new CheckBox(MainActivity.this);
                check.setButtonTintList(ColorStateList.valueOf(ACCENT));
                check.setClickable(false); check.setFocusable(false);
                row.addView(check,-2,-2);
            }
            App a=shown.get(i);
            ImageView image=(ImageView)row.getChildAt(0);
            try { image.setImageDrawable(a.info.loadIcon(getPackageManager())); }
            catch(RuntimeException ignored){ image.setImageDrawable(null); }
            LinearLayout lines=(LinearLayout)row.getChildAt(1);
            ((TextView)lines.getChildAt(0)).setText(a.name);
            ((TextView)lines.getChildAt(1)).setText(a.pkg);
            ((CheckBox)row.getChildAt(2)).setChecked(selected.contains(a.pkg));
            return row;
        }
    };
}
