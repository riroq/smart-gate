package pl.smartgate.ak52;

final class Geo {
    static boolean valid(double lat, double lon) {
        return Double.isFinite(lat) && Double.isFinite(lon) && Math.abs(lat)<=90 && Math.abs(lon)<=180;
    }
    static double distance(double a, double b, double c, double d) {
        if (!valid(a,b) || !valid(c,d)) return Double.NaN;
        double x=Math.sin(Math.toRadians(c-a)/2), y=Math.sin(Math.toRadians(d-b)/2);
        double h=x*x+Math.cos(Math.toRadians(a))*Math.cos(Math.toRadians(c))*y*y;
        return 6371000*2*Math.asin(Math.sqrt(Math.max(0,Math.min(1,h))));
    }
    static boolean inside(double a,double b,double c,double d,double radius) {
        return Double.isFinite(radius) && radius>0 && distance(a,b,c,d)<=radius;
    }
    private Geo() {}
}
