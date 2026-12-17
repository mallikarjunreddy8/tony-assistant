package com.tony.assistant;

import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.Locale;

/** Free weather from Open-Meteo (no key, no account). Call from a background thread. */
final class Weather {
    private Weather() {}

    /** Spoken weather report for a city, today or tomorrow. Throws if offline / not found. */
    static String report(String city, boolean tomorrow) throws Exception {
        JSONObject geo = new JSONObject(Brain.get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&name="
                + URLEncoder.encode(city, "UTF-8")));
        if (!geo.has("results") || geo.getJSONArray("results").length() == 0) return "I couldn't find a place called " + city + ".";
        JSONObject place = geo.getJSONArray("results").getJSONObject(0);
        String name = place.getString("name");
        String url = String.format(Locale.ROOT,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&timezone=auto&forecast_days=2"
                        + "&current=temperature_2m,apparent_temperature,weather_code,relative_humidity_2m,wind_speed_10m"
                        + "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code",
                place.getDouble("latitude"), place.getDouble("longitude"));
        JSONObject w = new JSONObject(Brain.get(url));
        JSONObject daily = w.getJSONObject("daily");
        int day = tomorrow ? 1 : 0;
        long hi = Math.round(daily.getJSONArray("temperature_2m_max").getDouble(day));
        long lo = Math.round(daily.getJSONArray("temperature_2m_min").getDouble(day));
        int rain = daily.getJSONArray("precipitation_probability_max").optInt(day, -1);
        String rainText = rain < 0 ? "" : rain >= 60 ? " High chance of rain, " + rain + " percent. Take an umbrella."
                : rain >= 30 ? " Some chance of rain, " + rain + " percent." : "";
        if (tomorrow) {
            return "Tomorrow in " + name + ": " + describe(daily.getJSONArray("weather_code").getInt(1))
                    + ", between " + lo + " and " + hi + " degrees." + rainText;
        }
        JSONObject now = w.getJSONObject("current");
        long temp = Math.round(now.getDouble("temperature_2m"));
        long feels = Math.round(now.getDouble("apparent_temperature"));
        String feel = Math.abs(feels - temp) >= 2 ? ", feels like " + feels : "";
        return "It's " + temp + " degrees" + feel + " and " + describe(now.getInt("weather_code")) + " in " + name
                + ". Today's high is " + hi + " and low is " + lo + "." + rainText;
    }

    static String describe(int code) {
        if (code == 0) return "clear sky";
        if (code <= 2) return "partly cloudy";
        if (code == 3) return "cloudy";
        if (code == 45 || code == 48) return "foggy";
        if (code >= 51 && code <= 57) return "drizzling";
        if (code >= 61 && code <= 67) return "raining";
        if (code >= 71 && code <= 77) return "snowing";
        if (code >= 80 && code <= 82) return "showers";
        if (code >= 95) return "thunderstorms";
        return "mixed weather";
    }
}
