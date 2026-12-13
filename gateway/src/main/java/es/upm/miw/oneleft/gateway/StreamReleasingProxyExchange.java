package es.upm.miw.oneleft.gateway;

import org.apache.hc.core5.http.io.EofSensorInputStream;
import org.springframework.cloud.gateway.server.mvc.config.GatewayMvcProperties;
import org.springframework.cloud.gateway.server.mvc.handler.RestClientProxyExchange;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;

/**
 * Proxy exchange of the gateway that lets go of a response whose client has gone (#162).
 * <p>
 * When the app closes a real-time stream (Server-Sent Events), the gateway notices on its next write and closes the
 * response of the service. Apache HttpClient closes a response by reading it to its end, to reuse the connection, and
 * a stream with a heartbeat never ends: the Tomcat thread stayed reading it until the service gave up (30 minutes),
 * and after a couple of hundred closed apps the gateway had no thread left for any request. Aborting the response
 * discards its connection instead, so the thread is free at once and the service sees its subscriber go.
 */
public class StreamReleasingProxyExchange extends RestClientProxyExchange {

    public StreamReleasingProxyExchange(RestClient restClient, GatewayMvcProperties properties) {
        super(restClient, properties);
    }

    @Override
    protected void closeResponse(ClientHttpResponse clientResponse, InputStream inputStream,
                                 IOException copyException) {
        if (copyException != null && inputStream instanceof EofSensorInputStream response) {
            try {
                response.abort();
            } catch (IOException abortException) {
                copyException.addSuppressed(abortException);
            }
            return;
        }
        super.closeResponse(clientResponse, inputStream, copyException);
    }
}
