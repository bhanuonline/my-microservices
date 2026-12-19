package testandlearn.corejava;

import java.util.*;
import java.util.stream.Collectors;

public class Product {
    private String category;
    private int price;
    private String name;
    private String id;
    public Product(String category, int price, String name, String id) {
        this.category = category;
        this.price = price;
        this.name = name;
        this.id = id;
    }

    public String getCategory() {
        return category;
    }
    public void setCategory(String category) {
        this.category = category;
    }
    public int getPrice() {
        return price;
    }
    public void setPrice(int price) {
        this.price = price;
    }

    public String getName() {
        return name;
    }
    public void setName(String name) {
        this.name = name;
    }

    public String getId() {
        return id;
    }
    public void setId(String id) {
        this.id = id;
    }
    @Override
    public String toString() {
        return category + ":" + price + ":" + name  + ":" + id;
    }
    public static void main(String[] args) {
        Product p1=new Product("Electronic", 100, "Sony Tv", "1");
        Product p2=new Product("Electronic", 200,"Lg Tv","2");
        Product p3=new Product("Electronic", 300,"Mi Tv","1");
        Product p4=new Product("Cloth", 400,"Shirt","4");
        Product p5=new Product("Cloth", 500,"Pant","5");
        Product p6=new Product("Cloth", 600,"Tshirt","6");

        Product p7=new Product("Furniture", 700,"table","7");
        Product p8=new Product("Furniture", 800,"Chair","7");
        Product p9=new Product("Furniture", 900,"bed","9");
        Product p10=new Product("Furniture", 1000,"Study table","10");

        Product p11=new Product("Toy", 1100,"car","11");
        Product p12=new Product("Toy", 1200,"Bus","11");
        Product p13=new Product("Toy", 1300,"Horse","13");
        Product p14=new Product("Toy", 1400,"drum","14");

        Product p15=new Product("Grocery", 1500,"Rice","15");
        Product p16=new Product("Grocery", 1600,"Gram","16");
        Product p17=new Product("Grocery", 1700,"Wheat","17");
        Product p18=new Product("Grocery", 1800,"Pea","18");
        Product p19=new Product("Grocery", 1900,"Pluse","19");

        List<Product> list=new ArrayList<>();
        list.add(p1);
        list.add(p2);
        list.add(p3);
        list.add(p4);
        list.add(p5);
        list.add(p6);
        list.add(p7);
        list.add(p8);

        list.add(p9);
        list.add(p10);
        list.add(p11);
        list.add(p12);
        list.add(p13);
        list.add(p14);
        list.add(p15);
        list.add(p16);
        list.add(p17);
        list.add(p18);
        list.add(p19);

        Map<String, Long> map = list.stream().collect(Collectors.groupingBy(Product::getCategory,Collectors.counting()));
        Map<String,Long> groupByCategoryAndTotal=list.stream().collect(Collectors.groupingBy(Product::getCategory,Collectors.summingLong(Product::getPrice)));
        Map<String, Long> groupByCate = list.stream().collect(Collectors.groupingBy(Product::getCategory,Collectors.counting()));

        Map<String,List<String>>categorygroupBYName=list.stream().collect(Collectors.groupingBy(Product::getCategory,Collectors.mapping(Product::getName,Collectors.toList())));
        Set<String> uniqueIds = new HashSet<>();

        Set<Product> productSet= list.stream().filter(i->!uniqueIds.add(i.getId())).collect(Collectors.toSet());


        double d=list.stream().filter(i-> {
            return i.getCategory().equals("Electronic");
        }).mapToDouble(Product::getPrice).sum();
        System.out.println(d);

        categorygroupBYName.forEach((k,v)->{
            //System.out.println(k+":"+v);
        });

        List<Integer> l= Arrays.asList(2,4,5,6,12,45,67,8,8);
        //l.stream().filter(i->i%2==0).forEach(System.out::println);
        //l.stream().filter(i->i%2!=0).forEach(System.out::println);
       // l.stream().max(Integer::compareTo).ifPresent(System.out::println);
       // l.stream().min(Integer::compareTo).ifPresent(System.out::println);

        List<Integer> temp=new ArrayList<>();
        List<Integer> duplicatelist=new ArrayList<>();
        for (int i = 0; i < l.size(); i++) {
            if(!temp.contains(l.get(i))){
                temp.add(l.get(i));
            }
            else {
                duplicatelist.add(l.get(i));
            }
        }
        temp.clear();
        System.out.println(duplicatelist);
    }
}
