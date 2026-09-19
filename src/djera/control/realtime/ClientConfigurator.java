package djera.control.realtime;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.websocket.ClientEndpointConfig;

public class ClientConfigurator extends ClientEndpointConfig.Configurator {
    @Override
    public void beforeRequest(Map<String, List<String>> headers) {
        headers.put("Cookie", Arrays.asList("CLTControlSecret=somesecretpassword"));
    }
}
