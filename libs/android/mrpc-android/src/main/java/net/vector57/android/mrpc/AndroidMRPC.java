package net.vector57.android.mrpc;

import android.content.Context;
import android.os.AsyncTask;
import android.os.Handler;

import net.vector57.mrpc.MRPC;
import net.vector57.mrpc.Message;
import net.vector57.mrpc.PathCacheEntry;
import net.vector57.mrpc.Result;

import java.net.InetAddress;
import java.net.SocketException;
import java.util.List;
import java.util.Map;

/**
 * Created by Vector on 11/12/2016.
 */

public class AndroidMRPC {
    private Handler mainHandler;
    private HttpMRPC httpMRPC;
    private String proxyUrl;
    private String bearerToken;
    public MRPC mrpc;

    public AndroidMRPC(Context mainContext, InetAddress broadcastAddress, Map<String, List<PathCacheEntry.UUIDEntry>> pathCache) throws SocketException {
        mrpc = new MRPC(broadcastAddress, pathCache);
        init(mainContext);
    }

    public AndroidMRPC(Context mainContext, String proxyURL) {
        this(mainContext, proxyURL, null);
    }

    public AndroidMRPC(Context mainContext, String proxyURL, String bearerToken) {
        httpMRPC = new HttpMRPC(mainContext, proxyURL, bearerToken);
        this.proxyUrl = proxyURL;
        this.bearerToken = bearerToken;
        init(mainContext);
    }

    public boolean matchesProxy(String url, String token) {
        String curUrl = proxyUrl == null ? "" : proxyUrl;
        String curTok = bearerToken == null ? "" : bearerToken;
        return curUrl.equals(url == null ? "" : url) && curTok.equals(token == null ? "" : token);
    }

    private void init(Context ctx) {
        mainHandler = new Handler(ctx.getApplicationContext().getMainLooper());
    }

    public boolean isHttpProxy() {
        return httpMRPC != null;
    }

    public void cancelStateQueries() {
        if (httpMRPC != null) {
            httpMRPC.cancelStateQueries();
        }
    }

    public void RPC(final String path, final Object value, final Result.Callback callback, final boolean resend) {
        if (httpMRPC != null) {
            httpMRPC.rpc(path, value, callback);
            return;
        }
        final Result.Callback wrappedCallback = new Result.Callback() {
            @Override
            public void onResult(final Message.Response response) {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onResult(response);
                    }
                });
            }
        };
        new AsyncTask<Void, Void, Void>() {
            @Override
            protected Void doInBackground(Void... voids) {
                if (mrpc != null) {
                    mrpc.RPC(path, value, callback == null ? null : wrappedCallback, resend);
                }
                return null;
            }
        }.execute();
    }

    public void close() {
        if (mrpc != null) {
            mrpc.close();
        }
        if (httpMRPC != null) {
            httpMRPC.close();
        }
    }
}
