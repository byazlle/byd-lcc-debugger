package com.byd.lcc.debug;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView tv = new TextView(this);
        tv.setText("LCC Debug Bridge ready.\nADB: am broadcast -a com.byd.lcc.CMD -p com.byd.lcc.debug --es cmd ping");
        setContentView(tv);
    }
}
