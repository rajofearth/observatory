package dev.observatory.probe;

/** System exemption and OEM background permission are different things. */
final class BatteryAccessPolicy {
    enum Status { EXEMPT, OPTIMIZED, UNKNOWN }
    enum Route { DIRECT_REQUEST, APP_DETAILS, SYSTEM_LIST }
    static Status status(Boolean systemExempt){
        return systemExempt==null?Status.UNKNOWN:systemExempt?Status.EXEMPT:Status.OPTIMIZED;
    }
    static String label(Status state){
        return state==Status.EXEMPT?"Exempt (Android)":state==Status.OPTIMIZED?"Not exempt":"Unknown";
    }
    static Route[] requestOrder(Status state){
        // Only request the direct system dialog for a confirmed non-exempt app.
        if(state==Status.EXEMPT)return new Route[0];
        if(state==Status.OPTIMIZED)return new Route[]{Route.DIRECT_REQUEST,Route.APP_DETAILS,Route.SYSTEM_LIST};
        return new Route[]{Route.APP_DETAILS,Route.SYSTEM_LIST};
    }
    static Route[] appInfoOrder(){return new Route[]{Route.APP_DETAILS,Route.SYSTEM_LIST};}
}
