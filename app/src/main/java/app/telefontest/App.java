package app.telefontest;

import android.app.Application;
import java.security.Security;
import org.conscrypt.Conscrypt;

public class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        try { Security.insertProviderAt(Conscrypt.newProvider(), 1); } catch (Throwable ignored) {}
    }
}
