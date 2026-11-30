import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/*
 * ===== PARKING SLOT MANAGEMENT (Web Version) =====
 *
 * FLOW:
 * 1. main() server start karta hai port 8080 par.
 * 2. Browser request bhejta hai, jaise:  /api/park?number=MH12AB1234&type=Car
 * 3. handle() method path dekhta hai aur switch-case se sahi function call karta hai
 *    (bilkul terminal wale menu jaisa: choice ki jagah path hai).
 * 4. ParkingLot ka function kaam karke JSON text return karta hai.
 * 5. Wo JSON browser ko wapas bhej diya jata hai, aur JavaScript page update kar deti hai.
 *
 * Run:  javac ParkingWebApp.java
 *       java ParkingWebApp
 * Open: http://localhost:8080
 */

// ---------- Vehicle class: ek gaadi ki details ----------
class Vehicle {
    String number;
    String type;               // "Bike" ya "Car"
    LocalDateTime entryTime;   // kab aayi

    Vehicle(String number, String type) {
        this.number = number;
        this.type = type;
        this.entryTime = LocalDateTime.now();
    }
}

// ---------- Slot class: ek parking slot ----------
class Slot {
    int slotNo;
    String type;               // is slot me kis type ki gaadi lag sakti hai
    Vehicle vehicle;           // null matlab slot khali hai

    Slot(int slotNo, String type) {
        this.slotNo = slotNo;
        this.type = type;
    }

    boolean isFree() {
        return vehicle == null;
    }
}

// ---------- ParkingLot class: saara main logic ----------
// Har function ek JSON text (String) return karta hai jo browser ko jaata hai.
class ParkingLot {
    private ArrayList<Slot> slots = new ArrayList<>();
    static final int BIKE_RATE = 10;   // per hour
    static final int CAR_RATE = 20;    // per hour
    static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");

    ParkingLot(int bikeSlots, int carSlots) {
        int no = 1;
        for (int i = 0; i < bikeSlots; i++) slots.add(new Slot(no++, "Bike"));
        for (int i = 0; i < carSlots; i++) slots.add(new Slot(no++, "Car"));
    }

    // 1. Gaadi park karo
    String parkVehicle(String number, String type) {
        if (!number.matches("[A-Z0-9]+")) return error("Number me sirf letters aur digits daalo!");
        if (!type.equals("Bike") && !type.equals("Car")) return error("Galat type!");
        if (findByNumber(number) != null) return error("Ye gaadi already parked hai!");

        for (Slot s : slots) {
            if (s.isFree() && s.type.equals(type)) {     // pehla khali slot jo same type ka ho
                s.vehicle = new Vehicle(number, type);
                return "{\"ok\":true, \"slotNo\":" + s.slotNo + "}";
            }
        }
        return error("Sorry, " + type + " ke liye koi slot khali nahi hai.");
    }

    // 2. Gaadi nikalo aur bill banao
    String removeVehicle(String number) {
        Slot s = findByNumber(number);
        if (s == null) return error("Is number ki gaadi parking me nahi mili.");

        Vehicle v = s.vehicle;
        LocalDateTime exit = LocalDateTime.now();
        long seconds = Duration.between(v.entryTime, exit).getSeconds();   // kitni der khadi rahi
        long hours = (long) Math.ceil(seconds / 3600.0);                    // adhe ghante ko bhi poora ghanta
        if (hours == 0) hours = 1;                                          // minimum 1 hour ka charge
        int rate = v.type.equals("Car") ? CAR_RATE : BIKE_RATE;
        long amount = hours * rate;

        saveToFile(v, exit, amount);
        s.vehicle = null;   // slot khali

        return "{\"ok\":true, \"bill\":{"
                + "\"number\":\"" + v.number + "\", "
                + "\"type\":\"" + v.type + "\", "
                + "\"slotNo\":" + s.slotNo + ", "
                + "\"entry\":\"" + v.entryTime.format(FMT) + "\", "
                + "\"exit\":\"" + exit.format(FMT) + "\", "
                + "\"seconds\":" + seconds + ", "
                + "\"hours\":" + hours + ", "
                + "\"rate\":" + rate + ", "
                + "\"amount\":" + amount + "}}";
    }

    // 3. Saare slots ki list (free / occupied)
    String getAllSlots() {
        String json = "{\"slots\":[";
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            if (i > 0) json += ",";
            json += "{\"slotNo\":" + s.slotNo + ", \"type\":\"" + s.type + "\", \"free\":" + s.isFree();
            if (!s.isFree()) {
                long seconds = Duration.between(s.vehicle.entryTime, LocalDateTime.now()).getSeconds();
                json += ", \"number\":\"" + s.vehicle.number + "\""
                      + ", \"entry\":\"" + s.vehicle.entryTime.format(FMT) + "\""
                      + ", \"seconds\":" + seconds;
            }
            json += "}";
        }
        return json + "]}";
    }

    // 4. Gaadi search karo
    String search(String number) {
        Slot s = findByNumber(number);
        if (s == null) return error("Gaadi nahi mili.");
        return "{\"ok\":true, \"slotNo\":" + s.slotNo
                + ", \"number\":\"" + s.vehicle.number + "\""
                + ", \"type\":\"" + s.vehicle.type + "\""
                + ", \"entry\":\"" + s.vehicle.entryTime.format(FMT) + "\"}";
    }

    // 5. History file padho (har line: number,type,entry,exit,amount)
    String getHistory() {
        String json = "{\"history\":[";
        try {
            Path file = Path.of("parking_history.txt");
            if (Files.exists(file)) {
                List<String> lines = Files.readAllLines(file);
                for (int i = 0; i < lines.size(); i++) {
                    String[] f = lines.get(i).split(",");
                    if (i > 0) json += ",";
                    json += "{\"number\":\"" + f[0] + "\", \"type\":\"" + f[1] + "\""
                          + ", \"entry\":\"" + f[2] + "\", \"exit\":\"" + f[3] + "\""
                          + ", \"amount\":" + f[4] + "}";
                }
            }
        } catch (IOException e) {
            return error("History file padh nahi paye.");
        }
        return json + "]}";
    }

    // Number se gaadi wala slot dhoondo (nahi mila to null)
    private Slot findByNumber(String number) {
        for (Slot s : slots) {
            if (!s.isFree() && s.vehicle.number.equalsIgnoreCase(number)) return s;
        }
        return null;
    }

    // File handling: bill ko history file me save karo (true = append mode)
    private void saveToFile(Vehicle v, LocalDateTime exit, long amount) {
        try (FileWriter fw = new FileWriter("parking_history.txt", true)) {
            fw.write(v.number + "," + v.type + "," + v.entryTime.format(FMT) + ","
                    + exit.format(FMT) + "," + amount + "\n");
        } catch (IOException e) {
            System.out.println("File me save nahi ho paya: " + e.getMessage());
        }
    }

    // Error ka JSON banao
    private String error(String msg) {
        return "{\"ok\":false, \"message\":\"" + msg + "\"}";
    }
}

// ---------- Main class: Web server ----------
public class ParkingWebApp {
    static ParkingLot lot = new ParkingLot(5, 5);   // 5 bike + 5 car slots

    public static void main(String[] args) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
        server.createContext("/", exchange -> handle(exchange));   // har request handle() me jaayegi
        server.start();
        System.out.println("===== PARKING SLOT MANAGEMENT =====");
        System.out.println("Server chal raha hai: http://localhost:8080");
        System.out.println("Band karne ke liye Ctrl + C dabao.");
    }

    // Har request yahan aati hai - terminal wale menu ki tarah switch-case
    static void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();        // jaise "/api/park"
        String query = exchange.getRequestURI().getRawQuery();   // jaise "number=MH12AB1234&type=Car"
        String number = getParam(query, "number").trim().toUpperCase().replace(" ", "");

        String reply;
        String contentType = "application/json";

        switch (path) {
            case "/":                       // website ka page
                reply = Files.readString(Path.of("index.html"));
                contentType = "text/html";
                break;
            case "/api/park":
                reply = lot.parkVehicle(number, getParam(query, "type"));
                break;
            case "/api/remove":
                reply = lot.removeVehicle(number);
                break;
            case "/api/slots":
                reply = lot.getAllSlots();
                break;
            case "/api/search":
                reply = lot.search(number);
                break;
            case "/api/history":
                reply = lot.getHistory();
                break;
            default:
                reply = "Page not found";
                contentType = "text/plain";
        }

        sendReply(exchange, reply, contentType);
    }

    // URL me se ek value nikalo, jaise getParam("number=MH12&type=Car", "type") -> "Car"
    static String getParam(String query, String name) {
        if (query == null) return "";
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=");
            if (kv.length == 2 && kv[0].equals(name)) {
                return URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
            }
        }
        return "";
    }

    // Browser ko jawab bhejo
    static void sendReply(HttpExchange exchange, String reply, String contentType) throws IOException {
        byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType + "; charset=utf-8");
        exchange.sendResponseHeaders(200, bytes.length);
        OutputStream os = exchange.getResponseBody();
        os.write(bytes);
        os.close();
    }
}
