package dev.xezn.liquidfiles;

interface IFileService {
    // رقم ثابت يستخدمه شيزوكو لإيقاف الخدمة
    void destroy() = 16777114;
    // كل عنصر: "نوع|حجم|تاريخ|اسم"، على دفعات حتى ما تتجاوز حد النقل
    String[] list(String path, int offset) = 1;
    ParcelFileDescriptor open(String path) = 2;
}
