package com.example.shareboxapp.data;


import java.time.LocalDate;
import java.text.NumberFormat;
import java.text.Normalizer;
import java.util.*;

public final class Models {
    private Models() {}
    public static final String EXTERNAL_PAYMENT = "Thanh toán ngoài ứng dụng. ShareBox không có ví và không tự xác minh chuyển khoản. Người nhận tự kiểm tra rồi xác nhận.";

    public enum Art { CAMERA, DRILL, LAPTOP, CHAIR, SPEAKER, BOOK, BIKE }
    public enum Status {
        ACTIVE("Đang hiển thị"), HIDDEN("Đã ẩn"), REMOVED("Đã gỡ");
        public final String label;
        Status(String label) { this.label = label; }
    }
    public enum NoticeType { CHAT, REQUEST, PAYMENT, STATUS, DISPUTE, RATING, HANDOVER, RETURN }
    public enum EntryType {
        INCOME("Thu"), EXPENSE("Chi"), HELD("Đang giữ"), REFUND("Đã hoàn"), DEDUCTION("Khấu trừ");
        public final String label;
        EntryType(String label) { this.label = label; }
    }

    public static final class Product {
        public final int id;
        public final String name, owner, category, location, condition, description, note;
        public final Art art;
        public final long rate, deposit;
        public final int quantity, goodReviews, rentals;
        public final boolean own;
        public final Status status;
        public final LocalDate posted;
        public final List<String> images;
        public Product(int id, String name, Art art, long rate, long deposit, String location, int quantity,
                       String owner, String category, String condition, String description, boolean own,
                       Status status, LocalDate posted, int goodReviews, int rentals, List<String> images, String note) {
            this.id=id; this.name=name; this.art=art; this.rate=rate; this.deposit=deposit;
            this.location=location; this.quantity=quantity; this.owner=owner; this.category=category;
            this.condition=condition; this.description=description; this.own=own; this.status=status;
            this.posted=posted; this.goodReviews=goodReviews; this.rentals=rentals;
            this.images=Collections.unmodifiableList(new ArrayList<>(images)); this.note=note;
        }
        public boolean hot() { return goodReviews >= 20 && rentals >= 30; }
        public boolean recent() { return !posted.isBefore(LocalDate.now().minusDays(3)); }
        public String price() { return rate == 0 ? "Miễn phí" : money(rate) + "/ngày"; }
        public Product status(Status next) {
            return new Product(id,name,art,rate,deposit,location,quantity,owner,category,condition,description,
                    own,next,posted,goodReviews,rentals,images,note);
        }
    }

    public static final class UserRating {
        public final double average;
        public final int count;

        public UserRating(double average,int count){
            if(!Double.isFinite(average)||average<1||average>5||count<1)
                throw new IllegalArgumentException("Invalid user rating summary");
            this.average=average;
            this.count=count;
        }
    }
    public static final class Profile {
        public final String name,email,phone,area,bio,photo;
        public final UserRating rating;
        public Profile(String name,String email,String phone,String area,String bio,String photo) {
            this(name,email,phone,area,bio,photo,null);
        }
        public final boolean isAdmin;
        public Profile(String name,String email,String phone,String area,String bio,String photo,UserRating rating) {
            this(name,email,phone,area,bio,photo,rating,false);
        }
        public Profile(String name,String email,String phone,String area,String bio,String photo,UserRating rating,boolean isAdmin) {
            this.isAdmin=isAdmin;
            this.name=name; this.email=email; this.phone=phone; this.area=area; this.bio=bio; this.photo=photo;
            this.rating=rating;
        }
    }
    public static final class Message {
        public final String text, time;
        public final boolean mine;
        private Message(String text,boolean mine,String time) {
            this.text=text;this.mine=mine;this.time=time;
        }
        public static Message text(String text,boolean mine,String time) { return new Message(text,mine,time); }
    }
    public static final class Conversation {
        public final int id, productId;
        public final String name, initials, avatarUrl;
        public final Message preview;
        public final List<Message> messages = new ArrayList<>();
        public final boolean hiddenInInbox, blockedByMe, blockedByOther;
        public final UserRating reputation;
        public boolean blocked(){return blockedByMe || blockedByOther;}
        public int unread;
        public Conversation(int id,int productId,String name,String initials,int unread,Message preview,boolean hiddenInInbox,boolean blockedByMe,boolean blockedByOther,UserRating reputation,String avatarUrl){
            this.avatarUrl=avatarUrl;
            this.id=id;this.productId=productId;this.name=name;this.initials=initials;this.unread=unread;
            this.preview=preview;
            this.hiddenInInbox=hiddenInInbox;this.blockedByMe=blockedByMe;
            this.blockedByOther=blockedByOther;
            this.reputation=reputation;
        }
        public Message latest() {
            if(!messages.isEmpty())return messages.get(messages.size()-1);
            return preview==null?Message.text("Bắt đầu trò chuyện",false,""):preview;
        }
    }

    public static final class Notice {
        public final int id, target;
        public final NoticeType type;
        public final String title,body,time;
        public boolean read;
        public Notice(int id,NoticeType type,String title,String body,String time,int target,boolean read) {
            this.id=id;this.type=type;this.title=title;this.body=body;this.time=time;this.target=target;this.read=read;
        }
    }
    public static final class BookedRange {
        public final LocalDate start, end;
        public BookedRange(LocalDate start, LocalDate end) {
            this.start = start;
            this.end = end;
        }
        public boolean overlaps(LocalDate from, LocalDate to) {
            return !to.isBefore(start) && !from.isAfter(end);
        }
    }

    public static final class FinanceSummary {
        public final long revenue, held, incoming, refunds;
        public final List<Entry> recent;
        public FinanceSummary(long revenue, long held, long incoming, long refunds, List<Entry> recent) {
            this.revenue = revenue;
            this.held = held;
            this.incoming = incoming;
            this.refunds = refunds;
            this.recent = recent;
        }
    }

    public static final class Entry {
        public final String title, sourceType;
        public final long amount;
        public final EntryType type;
        public final LocalDate date;
        public Entry(String title,long amount,EntryType type,LocalDate date) {
            this(title,amount,type,date,type.label);
        }
        public Entry(String title,long amount,EntryType type,LocalDate date,String sourceType) {
            this.title=title;this.amount=amount;this.type=type;this.date=date;this.sourceType=sourceType;
        }
    }
    public static final class State {
        public final List<Product> products=new ArrayList<>();
        public final Map<Integer,Conversation> chats=new LinkedHashMap<>();
        public final Set<Integer> favorites=new LinkedHashSet<>();
        public final List<Notice> notices=new ArrayList<>();
        public final List<Entry> entries=new ArrayList<>();
        public final List<Message> assistant=new ArrayList<>();
        public Profile profile=new Profile("","","","","",null);
        public boolean dark, assistantBusy;
        public Product product(int id) { for (Product p:products) if(p.id==id)return p; return null; }
    }
    public static String money(long amount) { return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount)+"đ"; }
    public static String search(String text) {
        return Normalizer.normalize(text,Normalizer.Form.NFD).replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT).replace('đ','d').trim();
    }
    public static String initials(String text) {
        String[] parts=text.trim().split("\\s+");
        StringBuilder b=new StringBuilder();
        for(int i=Math.max(0,parts.length-2);i<parts.length;i++) if(!parts[i].isEmpty()) b.appendCodePoint(parts[i].codePointAt(0));
        return b.toString().toUpperCase(Locale.ROOT);
    }
}
