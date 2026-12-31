package com.sungiepoo.seniormedlog;

import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(MedAlarmPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
